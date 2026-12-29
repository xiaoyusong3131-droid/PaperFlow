package com.paperflow.editor;

import com.tom_roush.fontbox.cmap.CMap;
import com.tom_roush.fontbox.cmap.CMapParser;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdmodel.PDResources;
import com.tom_roush.pdfbox.pdmodel.font.*;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColorSpace;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import com.tom_roush.pdfbox.pdmodel.graphics.state.*;
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode;
import com.tom_roush.pdfbox.util.Matrix;
import com.tom_roush.pdfbox.text.TextPosition;
import java.io.*;
import java.util.*;

/** A persistent style refers to the original page's font resource, never to a
 * replacement Android typeface. All fields are independent of a PDDocument
 * instance, so rollback, undo and export/reopen do not leave stale font objects. */
final class OriginalFontStyle {
    final String fontKey,fontName;
    final boolean embedded;
    boolean colorVerified;
    String renderingIntent;
    // normalized rendering matrix, original CTM, Tc, Tw, Tr, stroke parameters,
    // and fill/stroke opacity. Font size is the effective vertical size.
    final float[] v;
    final ColorSpec fill,stroke;
    final float[] dash;
    final Map<String,byte[]> observed=new LinkedHashMap<>();
    final Map<String,Float> pairSpacing=new LinkedHashMap<>();
    private static final int LIMIT=4096;
    private static COSName key(String s){return COSName.getPDFName(s);}
    private OriginalFontStyle(String key,String name,boolean embedded,float[] v,
                              ColorSpec fill,ColorSpec stroke,float[] dash){
        fontKey=key;fontName=name;this.embedded=embedded;this.v=v;
        this.fill=fill;this.stroke=stroke;this.dash=dash;
    }
    private static final class ColorSpec {
        final String space;final float[] values;
        ColorSpec(String s,float[] a){space=s;values=a.clone();}
        static ColorSpec capture(PDResources resources,PDColor color)throws IOException{
            PDColorSpace space=color.getColorSpace();
            String name=space.getName();
            if("Pattern".equals(name))throw new IOException("图案填充文字暂不支持保真编辑");
            // Device color spaces are intrinsic PDF names, not resource aliases.
            // Keep their actual class and never ask PDResources to resolve them.
            if(space instanceof PDDeviceGray)name="DeviceGray";
            else if(space instanceof PDDeviceRGB)name="DeviceRGB";
            else if(space instanceof PaperFlowDeviceCMYK)name="DeviceCMYK";
            else{
                String found=null;
                for(COSName n:resources.getColorSpaceNames()){
                    try{
                        PDColorSpace other=resources.getColorSpace(n);
                        if(other!=null&&Objects.equals(space.getCOSObject(),other.getCOSObject())){
                            found=n.getName();break;
                        }
                    }catch(IOException|RuntimeException ignored){}
                }
                if(found==null)throw new IOException("原文字颜色空间无法保留");
                name=found;
            }
            float[] a=color.getComponents();
            if(a.length==0||a.length>32||a.length!=space.getNumberOfComponents()||!finite(a))
                throw new IOException("原文字颜色无法识别");
            return new ColorSpec(name,a);
        }
        boolean same(ColorSpec o){
            if(o==null||!space.equals(o.space)||values.length!=o.values.length)return false;
            for(int i=0;i<values.length;i++)if(Math.abs(values[i]-o.values[i])>1e-6f)return false;
            return true;
        }
        COSDictionary save(){
            COSDictionary d=new COSDictionary();d.setString(key("Space"),space);
            d.setItem(key("Values"),array(values));return d;
        }
        static ColorSpec read(COSBase raw){
            if(!(raw instanceof COSDictionary))return null;
            COSDictionary d=(COSDictionary)raw;String s=d.getString(key("Space"));
            float[] a=readArray(d.getDictionaryObject(key("Values")),32);
            return s==null||a==null||a.length==0?null:new ColorSpec(s,a);
        }
        void draw(PDResources resources,List<Object> out,boolean stroke)throws IOException{
            // Emit the PDF shorthand operators for built-in device spaces.
            // This avoids a resource-name lookup that may substitute DeviceRGB
            // for DeviceCMYK in PdfBox-Android 2.0.27.0.
            if("DeviceGray".equals(space)){
                if(values.length!=1)throw new IOException("原始灰度分量数量无效");
                nums(out,stroke?"G":"g",values);return;
            }
            if("DeviceRGB".equals(space)){
                if(values.length!=3)throw new IOException("原始 RGB 分量数量无效");
                nums(out,stroke?"RG":"rg",values);return;
            }
            if("DeviceCMYK".equals(space)){
                if(values.length!=4)throw new IOException("原始 CMYK 分量数量无效");
                nums(out,stroke?"K":"k",values);return;
            }
            PDColorSpace actual=resources.getColorSpace(key(space));
            if(actual==null||actual.getNumberOfComponents()!=values.length)
                throw new IOException("原文字颜色空间已丢失或改变，请重新打开原始 PDF");
            op(out,stroke?"CS":"cs",key(space));
            for(float n:values)out.add(new COSFloat(n));
            op(out,stroke?"SCN":"scn");
        }
    }
    static OriginalFontStyle capture(PDResources resources,PDGraphicsState g,Matrix tm,
                                     float size,List<COSBase> operands,List<TextPosition> positions)throws IOException{
        if(resources==null||g==null||tm==null||size<=0)return null;
        PDTextState ts=g.getTextState();PDFont font=ts.getFont();
        if(font==null||font instanceof PDType3Font||font.isVertical()||font.isDamaged())return null;
        if(g.getSoftMask()!=null||g.getBlendMode()!=BlendMode.NORMAL||
           g.isOverprint()||g.isNonStrokingOverprint()||g.isAlphaSource())return null;
        COSBase transfer=g.getTransfer();
        if(transfer!=null&&!key("Identity").equals(transfer)&&!key("Default").equals(transfer))return null;
        String name=null;
        COSBase fonts=resources.getCOSObject().getDictionaryObject(COSName.FONT);
        if(fonts instanceof COSDictionary){
            COSDictionary dictionary=(COSDictionary)fonts;
            for(COSName n:resources.getFontNames()){
                if(Objects.equals(dictionary.getDictionaryObject(n),font.getCOSObject())){
                    name=n.getName();break;
                }
            }
        }
        if(name==null||font.getName()==null||ts.getFontSize()<=0)return null;
        Matrix ctm=g.getCurrentTransformationMatrix();
        float a=tm.getScaleX()/size,b=tm.getShearY()/size,
              c=tm.getShearX()/size,d=tm.getScaleY()/size;
        float ca=ctm.getScaleX(),cb=ctm.getShearY(),cc=ctm.getShearX(),cd=ctm.getScaleY();
        // The existing editor selects horizontal lines. Preserve slant but
        // reject rotated or degenerate matrices instead of guessing a style.
        if(a<=0||d<=0||Math.abs(b)>.001f||Math.abs(ca*cd-cb*cc)<1e-8f)return null;
        float ratio=size/ts.getFontSize();
        int mode=ts.getRenderingMode().intValue();
        if(mode<0||mode>2)return null;
        float[] values={a,b,c,d,ca,cb,cc,cd,ts.getCharacterSpacing()*ratio,
            ts.getWordSpacing()*ratio,mode,g.getLineWidth(),g.getLineCap().ordinal(),
            g.getLineJoin().ordinal(),g.getMiterLimit(),g.getLineDashPattern().getPhase(),
            (float)g.getNonStrokeAlphaConstant(),(float)g.getAlphaConstant()};
        float[] dash=g.getLineDashPattern().getDashArray();
        if(!finite(values)||!finite(dash)||dash.length>64)return null;
        ColorSpec fill=ColorSpec.capture(resources,g.getNonStrokingColor());
        ColorSpec stroke=ColorSpec.capture(resources,g.getStrokingColor());
        OriginalFontStyle style=new OriginalFontStyle(name,font.getName(),font.isEmbedded(),values,fill,stroke,dash);
        style.colorVerified=true;
        if(g.getRenderingIntent()!=null){
            // PDFBox's enum names map to the PDF names used by the ri operator.
            switch(g.getRenderingIntent().name()){
                case "ABSOLUTE_COLORIMETRIC":style.renderingIntent="AbsoluteColorimetric";break;
                case "RELATIVE_COLORIMETRIC":style.renderingIntent="RelativeColorimetric";break;
                case "SATURATION":style.renderingIntent="Saturation";break;
                case "PERCEPTUAL":style.renderingIntent="Perceptual";break;
                default:return null;
            }
        }
        style.remember(font,operands);
        style.rememberSpacing(font,positions,size);
        return style;
    }
    static String normalizedPostScriptName(String name){
        if(name==null)return "";
        return name.replaceFirst("^[A-Z]{6}\\+","");
    }
    OriginalFontStyle withFullFont(PDResources resources,String resourceKey,PDFont full)throws IOException{
        if(!(full instanceof PDType0Font)||!full.isEmbedded()||full.isDamaged()||full.isVertical())
            throw new IOException("导入的字体无法作为可嵌入的横排 TrueType 字体使用");
        String expected=normalizedPostScriptName(fontName);
        String actual=normalizedPostScriptName(full.getName());
        if(expected.isEmpty()||!expected.equals(actual))
            throw new IOException("字体不匹配。原 PDF 字体为 "+expected+
                "，导入字体为 "+actual+"。请导入同一字体版本、同一字重的完整 TTF 文件。");
        PDFont original=font(resources);
        int compared=0;
        for(Map.Entry<String,byte[]> entry:observed.entrySet()){
            Glyph oldGlyph=validate(original,entry.getKey(),entry.getValue(),1f);
            if(oldGlyph==null)continue;
            byte[] candidate;
            try{candidate=full.encode(entry.getKey());}
            catch(IOException|RuntimeException e){continue;}
            Glyph newGlyph=validate(full,entry.getKey(),candidate,1f);
            if(newGlyph==null)continue;
            float tolerance=Math.max(.02f,Math.abs(oldGlyph.width)*.005f);
            if(Math.abs(oldGlyph.width-newGlyph.width)>tolerance)
                throw new IOException("导入字体名称相同，但已有字符的字宽与原 PDF 不一致。"+
                    "请寻找同一版本的完整字体，避免新增文字与原文宽度不同。");
            compared++;
            if(compared>=24)break;
        }
        if(compared==0)
            throw new IOException("无法用原文已有字形验证导入字体。请确认它是同一版本、同一字重的完整 TTF。");
        OriginalFontStyle copy=new OriginalFontStyle(resourceKey,full.getName(),true,
            v.clone(),fill,stroke,dash.clone());
        copy.colorVerified=colorVerified;
        copy.renderingIntent=renderingIntent;
        copy.observed.putAll(observed);
        copy.pairSpacing.putAll(pairSpacing);
        return copy;
    }
    OriginalFontStyle withSimilarFont(String resourceKey,PDFont full)throws IOException{
        if(!(full instanceof PDType0Font)||!full.isEmbedded()||full.isDamaged()||full.isVertical())
            throw new IOException("推荐字体无法安全嵌入");
        OriginalFontStyle copy=new OriginalFontStyle(resourceKey,full.getName(),true,
            v.clone(),fill,stroke,dash.clone());
        copy.colorVerified=colorVerified;
        copy.renderingIntent=renderingIntent;
        // Never reuse original glyph codes or pair spacing with a different font.
        return copy;
    }
    boolean same(OriginalFontStyle o){
        if(o==null||!fontKey.equals(o.fontKey)||!fontName.equals(o.fontName)||
            embedded!=o.embedded||colorVerified!=o.colorVerified||
            !Objects.equals(renderingIntent,o.renderingIntent)||!fill.same(o.fill)||!stroke.same(o.stroke)||
            !Arrays.equals(dash,o.dash))return false;
        for(int i=0;i<v.length;i++)if(Math.abs(v[i]-o.v[i])>1e-5f*Math.max(1,Math.abs(v[i])))return false;
        return true;
    }
    void merge(OriginalFontStyle o){
        if(o==null)return;
        for(Map.Entry<String,byte[]> e:o.observed.entrySet())if(observed.size()<LIMIT)
            observed.putIfAbsent(e.getKey(),e.getValue());
        for(Map.Entry<String,Float> e:o.pairSpacing.entrySet())if(pairSpacing.size()<LIMIT)
            pairSpacing.putIfAbsent(e.getKey(),e.getValue());
    }
    private static String pair(String a,String b){return a.length()+":"+a+b;}
    private void rememberSpacing(PDFont font,List<TextPosition> ps,float size){
        for(int i=0;i+1<ps.size()&&pairSpacing.size()<LIMIT;i++){
            TextPosition a=ps.get(i),b=ps.get(i+1);
            String u=a.getUnicode(),next=b.getUnicode();
            if(u==null||next==null||u.isEmpty()||next.isEmpty())continue;
            Glyph g=validate(font,u,observed.get(u),size);
            if(g==null)continue;
            float extra=(b.getX()-a.getX()-g.width)/size;
            if(Float.isFinite(extra)&&Math.abs(extra)<=.5f)
                pairSpacing.putIfAbsent(pair(u,next),extra);
        }
    }
    private void remember(PDFont font,List<COSBase> operands){
        for(COSBase b:operands){
            if(b instanceof COSString)rememberString(font,(COSString)b);
            else if(b instanceof COSArray){
                COSArray a=(COSArray)b;
                for(int k=0;k<a.size();k++)if(a.getObject(k) instanceof COSString)
                    rememberString(font,(COSString)a.getObject(k));
            }
        }
    }
    private void rememberString(PDFont font,COSString string){
        byte[] bytes=string.getBytes();ByteArrayInputStream in=new ByteArrayInputStream(bytes);
        try{
            while(in.available()>0&&observed.size()<LIMIT){
                int start=bytes.length-in.available(),code=font.readCode(in);
                int end=bytes.length-in.available();if(end<=start)break;
                String u=font.toUnicode(code);
                if(u!=null&&!u.isEmpty()&&u.length()<=16&&u.indexOf('\uFFFD')<0)
                    observed.putIfAbsent(u,Arrays.copyOfRange(bytes,start,end));
            }
        }catch(IOException|RuntimeException ignored){}
    }
    COSDictionary save(){
        COSDictionary d=new COSDictionary();
        d.setString(key("FontKey"),fontKey);d.setString(key("FontName"),fontName);
        d.setBoolean(key("Embedded"),embedded);d.setItem(key("Values"),array(v));
        d.setBoolean(key("ColorVerified"),colorVerified);
        if(renderingIntent!=null)d.setString(key("RenderingIntent"),renderingIntent);
        d.setItem(key("Fill"),fill.save());d.setItem(key("Stroke"),stroke.save());
        d.setItem(key("Dash"),array(dash));
        COSArray map=new COSArray();
        for(Map.Entry<String,byte[]> e:observed.entrySet()){
            map.add(new COSString(e.getKey()));map.add(new COSString(e.getValue()));
        }
        d.setItem(key("Glyphs"),map);
        COSArray spacing=new COSArray();
        for(Map.Entry<String,Float> e:pairSpacing.entrySet()){
            spacing.add(new COSString(e.getKey()));spacing.add(new COSFloat(e.getValue()));
        }
        d.setItem(key("PairSpacing"),spacing);return d;
    }
    static OriginalFontStyle read(COSBase raw){
        if(!(raw instanceof COSDictionary))return null;
        COSDictionary d=(COSDictionary)raw;
        String k=d.getString(key("FontKey")),name=d.getString(key("FontName"));
        float[] v=readArray(d.getDictionaryObject(key("Values")),18),
            dash=readArray(d.getDictionaryObject(key("Dash")),64);
        ColorSpec fill=ColorSpec.read(d.getDictionaryObject(key("Fill"))),
            stroke=ColorSpec.read(d.getDictionaryObject(key("Stroke")));
        if(k==null||name==null||v==null||v.length!=18||dash==null||fill==null||stroke==null||
           v[0]<=0||v[3]<=0||Math.abs(v[4]*v[7]-v[5]*v[6])<1e-8f||
           v[10]<0||v[10]>2||v[16]<0||v[16]>1||v[17]<0||v[17]>1)return null;
        OriginalFontStyle s=new OriginalFontStyle(k,name,d.getBoolean(key("Embedded"),false),v,fill,stroke,dash);
        s.colorVerified=d.getBoolean(key("ColorVerified"),false);
        s.renderingIntent=d.getString(key("RenderingIntent"));
        if(s.renderingIntent!=null&&!Arrays.asList("AbsoluteColorimetric","RelativeColorimetric",
            "Saturation","Perceptual").contains(s.renderingIntent))return null;
        COSBase rawMap=d.getDictionaryObject(key("Glyphs"));
        if(rawMap instanceof COSArray){
            COSArray a=(COSArray)rawMap;
            for(int i=0;i+1<a.size()&&s.observed.size()<LIMIT;i+=2){
                if(a.getObject(i) instanceof COSString&&a.getObject(i+1) instanceof COSString){
                    String u=((COSString)a.getObject(i)).getString();
                    byte[] b=((COSString)a.getObject(i+1)).getBytes();
                    if(!u.isEmpty()&&u.length()<=16&&b.length>0&&b.length<=64)s.observed.put(u,b);
                }
            }
        }
        COSBase rawSpacing=d.getDictionaryObject(key("PairSpacing"));
        if(rawSpacing instanceof COSArray){
            COSArray a=(COSArray)rawSpacing;
            for(int i=0;i+1<a.size()&&s.pairSpacing.size()<LIMIT;i+=2)
                if(a.getObject(i) instanceof COSString&&a.getObject(i+1) instanceof COSNumber){
                    String pair=((COSString)a.getObject(i)).getString();
                    float v2=((COSNumber)a.getObject(i+1)).floatValue();
                    if(pair.length()<=36&&Float.isFinite(v2)&&Math.abs(v2)<=.5f)
                        s.pairSpacing.put(pair,v2);
                }
        }
        return s;
    }
    private static boolean finite(float[] a){for(float x:a)if(!Float.isFinite(x))return false;return true;}
    private static COSArray array(float[] a){COSArray out=new COSArray();for(float n:a)out.add(new COSFloat(n));return out;}
    private static float[] readArray(COSBase raw,int limit){
        if(!(raw instanceof COSArray))return null;COSArray a=(COSArray)raw;
        if(a.size()>limit)return null;float[] v=new float[a.size()];
        for(int i=0;i<v.length;i++){
            COSBase b=a.getObject(i);if(!(b instanceof COSNumber))return null;
            v[i]=((COSNumber)b).floatValue();
        }
        return finite(v)?v:null;
    }
    private PDFont font(PDResources resources)throws IOException{
        PDFont f=resources==null?null:resources.getFont(key(fontKey));
        if(f==null||!fontName.equals(f.getName())||f.isEmbedded()!=embedded||f.isDamaged())
            throw new IOException("原字体资源已改变或缺失，请重新打开原始 PDF");
        return f;
    }
    static final class Encoded {
        final COSArray[] lines;final float[] widths;
        Encoded(int n){lines=new COSArray[n];widths=new float[n];}
    }
    private static final class Glyph {
        final byte[] bytes;final float width,trailing;
        Glyph(byte[] b,float w,float trailing){bytes=b;width=w;this.trailing=trailing;}
    }
    /** Validate reverse encoding and actual glyph availability before writing.
     * A font's encode() alone is not sufficient for loaded subset CID fonts. */
    private Glyph validate(PDFont font,String expected,byte[] bytes,float size){
        if(bytes==null||bytes.length==0||bytes.length>64)return null;
        ByteArrayInputStream in=new ByteArrayInputStream(bytes);
        StringBuilder decoded=new StringBuilder();float width=0,trailing=0;
        try{
            while(in.available()>0){
                int before=in.available(),code=font.readCode(in),len=before-in.available();
                if(len<=0||code==0)return null;
                String u=font.toUnicode(code);
                if(u==null||u.isEmpty())return null;
                boolean space=u.equals(" ");
                boolean has=font instanceof PDType0Font?((PDType0Font)font).hasGlyph(code):
                    font instanceof PDSimpleFont&&((PDSimpleFont)font).hasGlyph(
                        ((PDSimpleFont)font).getEncoding().getName(code));
                if(!has&&!space)return null;
                float w=font.getWidth(code)*size/1000f;
                if(!Float.isFinite(w)||w<0||(!has&&w<=0))return null;
                trailing=(v[8]+(len==1&&code==32?v[9]:0))*v[0];
                decoded.append(u);width+=w*v[0]+trailing;
            }
            if(!expected.contentEquals(decoded)||!Float.isFinite(width))return null;
            return new Glyph(bytes,width,trailing);
        }catch(IOException|RuntimeException e){return null;}
    }
    private Glyph lookup(PDFont font,CMap cmap,String u,float size){
        Glyph g=validate(font,u,observed.get(u),size);
        if(g==null&&cmap!=null)g=validate(font,u,cmap.getCodesFromUnicode(u),size);
        if(g==null)try{g=validate(font,u,font.encode(u),size);}catch(IOException|RuntimeException ignored){}
        if(g!=null&&observed.size()<LIMIT)observed.putIfAbsent(u,g.bytes);
        return g;
    }
    Encoded encode(PDResources resources,String[] lines,float size)throws IOException{
        PDFont font=font(resources);CMap cmap=null;
        COSBase raw=font.getCOSObject().getDictionaryObject(COSName.TO_UNICODE);
        if(raw instanceof COSStream)try(InputStream in=((COSStream)raw).createInputStream()){
            cmap=new CMapParser().parse(in);
        }catch(IOException|RuntimeException ignored){}
        Encoded result=new Encoded(lines.length);Map<String,Glyph> cache=new HashMap<>();
        Set<String> missing=new LinkedHashSet<>();
        for(int k=0;k<lines.length;k++){
            String line=lines[k];COSArray out=new COSArray();
            float width=0,trailing=0;String previous=null;
            for(int i=0;i<line.length();){
                int end=i+Character.charCount(line.codePointAt(i));
                String u=line.substring(i,end);
                Glyph g=cache.get(u);
                if(g==null)g=lookup(font,cmap,u,size);
                // Some subset fonts expose a ligature only as a multi-character code.
                if(g==null){
                    int next=end;
                    for(int n=1;n<4&&next<line.length();n++){
                        next+=Character.charCount(line.codePointAt(next));
                        String longer=line.substring(i,next);
                        g=lookup(font,cmap,longer,size);
                        if(g!=null){u=longer;end=next;break;}
                    }
                }
                if(g==null){missing.add(u);i=end;previous=null;continue;}
                if(previous!=null){
                    Float extra=pairSpacing.get(pair(previous,u));
                    if(extra!=null&&Math.abs(extra)>1e-5f){
                        out.add(new COSFloat(-extra*1000f/v[0]));width+=extra*size;
                    }
                }
                cache.put(u,g);out.add(new COSString(g.bytes));width+=g.width;
                trailing=g.trailing;previous=u;i=end;
            }
            result.lines[k]=out;result.widths[k]=Math.max(0,width-trailing);
        }
        if(!missing.isEmpty()){
            StringBuilder sample=new StringBuilder();int n=0;
            for(String u:missing){if(n++==12){sample.append("…");break;}sample.append("「").append(u).append("」");}
            throw new IOException("原字体 "+fontName+" 缺少或无法安全编码 "+sample+
                "。为保持原文外观，未替换字体；请修改这些字符或使用包含完整字体的原 PDF。");
        }
        return result;
    }
    private static void op(List<Object> out,String name,Object... operands){
        Collections.addAll(out,operands);out.add(Operator.getOperator(name));
    }
    private static void nums(List<Object> out,String name,float... a){
        for(float n:a)out.add(new COSFloat(n));op(out,name);
    }
    List<Object> draw(PDResources resources,String id,Encoded encoded,float size,float x,float y,
                      TextBlockLayout.Plan plan)throws IOException{
        font(resources);List<Object> out=new ArrayList<>();
        op(out,"BMC",key(id));op(out,"q");
        // Keep the original CTM's linear part so stroked/synthetic-bold text
        // uses the original stroke width and join geometry.
        nums(out,"cm",v[4],v[5],v[6],v[7],0,0);
        if(renderingIntent!=null)op(out,"ri",key(renderingIntent));
        fill.draw(resources,out,false);stroke.draw(resources,out,true);
        if(v[16]!=1||v[17]!=1){
            PDExtendedGraphicsState gs=new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(v[16]);gs.setStrokingAlphaConstant(v[17]);
            op(out,"gs",resources.add(gs));
        }
        nums(out,"w",v[11]);op(out,"J",COSInteger.get((int)v[12]));
        op(out,"j",COSInteger.get((int)v[13]));nums(out,"M",v[14]);
        op(out,"d",array(dash),COSInteger.get((int)v[15]));
        op(out,"BT");op(out,"Tf",key(fontKey),new COSFloat(size));
        op(out,"Tr",COSInteger.get((int)v[10]));nums(out,"Tc",v[8]);nums(out,"Tw",v[9]);
        nums(out,"Tz",100);nums(out,"Ts",0);
        for(int k=0;k<encoded.lines.length;k++){
            if(encoded.lines[k].size()==0)continue;
            float lineY=y-k*plan.advance;
            float[] tm;
            try{tm=OriginalTextFit.relativeMatrix(v[0],v[1],v[2],v[3],
                v[4],v[5],v[6],v[7],x,lineY);}
            catch(IllegalArgumentException e){throw new IOException(e.getMessage(),e);}
            nums(out,"Tm",tm);
            op(out,"TJ",encoded.lines[k]);
        }
        op(out,"ET");op(out,"Q");op(out,"EMC");return out;
    }
}
