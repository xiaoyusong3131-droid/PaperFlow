package com.paperflow.editor;

import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.text.*;
import android.text.style.*;
import java.io.*;
import java.util.*;
import org.w3c.dom.*;
import static com.paperflow.editor.DocxPackage.*;

/**
 * Offline OOXML reflow renderer. It uses Android text shaping, rather than exporting
 * plain extracted text or sending the document to an external conversion service.
 * It is deliberately not represented as the Microsoft Word pagination engine.
 */
final class DocxPdfConverter {
    static final class Result {
        final int pages;final String warning;
        Result(int p,String w){pages=p;warning=w;}
    }
    private static float clamp(float n,float min,float max){return Math.max(min,Math.min(max,n));}
    private final DocxPackage pkg;
    private final ConversionSession session;
    private final long imageBudget=Math.min(12000000L,Math.max(2000000L,Runtime.getRuntime().maxMemory()/24L));
    private final Map<String,String> rels;
    private final Map<String,Element> styles=new HashMap<>();
    private final Map<String,String> numAbstract=new HashMap<>();
    private final Map<String,Element> abstracts=new HashMap<>();
    private final Map<String,Integer> counters=new HashMap<>();
    private final Map<String,Bitmap> images=new HashMap<>();
    private final Set<String> warnings=new LinkedHashSet<>();
    private Element defaults,defaultParagraph;
    private String defaultStyle="";
    private long imagePixels;
    private int width=595,height=842;
    private float left=54,right=54,top=54,bottom=54;
    private String header="",footer="";
    private final Paint linePaint=new Paint(Paint.ANTI_ALIAS_FLAG);

    private DocxPdfConverter(DocxPackage p,ConversionSession session)throws IOException{
        pkg=p;this.session=session;ConversionSession.check(session);rels=p.relationships("word/document.xml");
        Document st=p.xml("word/styles.xml");
        if(st!=null){
            Element d=first(st,"docDefaults");
            defaults=child(child(d,"rPrDefault"),"rPr");
            defaultParagraph=child(child(d,"pPrDefault"),"pPr");
            for(Element e:children(st.getDocumentElement())){
                if(is(e,"style")){
                    styles.put(attr(e,"styleId"),e);
                    if("paragraph".equals(attr(e,"type"))&&"1".equals(attr(e,"default")))defaultStyle=attr(e,"styleId");
                }
            }
        }
        Document numbering=p.xml("word/numbering.xml");
        if(numbering!=null)for(Element e:children(numbering.getDocumentElement())){
            if(is(e,"num"))numAbstract.put(attr(e,"numId"),val(child(e,"abstractNumId")));
            else if(is(e,"abstractNum"))abstracts.put(attr(e,"abstractNumId"),e);
        }
        warnings.add("Word 字体由设备字体近似呈现；分页和复杂排版可能与 Word 不同。");
    }
    static Result convert(File docx,File output)throws IOException{return convert(docx,output,null);}
    static Result convert(File docx,File output,ConversionSession session)throws IOException{
        ConversionSession.check(session);
        try(DocxPackage p=new DocxPackage(docx)){
            DocxPdfConverter converter=new DocxPdfConverter(p,session);
            try{return converter.render(output);}
            catch(StackOverflowError e){throw new IOException("Word 文档的结构嵌套过深",e);}
            finally{for(Bitmap b:converter.images.values())if(b!=null&&!b.isRecycled())b.recycle();}
        }
    }
    private Result render(File output)throws IOException{
        Document document=pkg.xml("word/document.xml");
        Element body=first(document,"body");
        if(body==null)throw new IOException("Word 文档没有正文");
        Element section=child(body,"sectPr");
        if(section==null)section=first(body,"sectPr");
        configurePage(section);
        if(document.getElementsByTagNameNS("*","sectPr").getLength()>1)
            warnings.add("多个分节统一使用末尾分节的页面设置。");
        if(first(body,"txbxContent")!=null||first(body,"anchor")!=null||first(body,"altChunk")!=null)
            warnings.add("浮动对象、文本框或嵌入对象可能无法保持原位置。");
        if(first(body,"oMath")!=null||first(body,"chart")!=null||first(body,"object")!=null||first(body,"altChunk")!=null)
            warnings.add("公式、图表和嵌入式对象暂不能完整重建。");
        if(first(body,"footnoteReference")!=null||first(body,"endnoteReference")!=null)
            warnings.add("暂不转换脚注和尾注。");
        PdfDocument pdf=new PdfDocument();Flow flow=new Flow(pdf);
        try{
            flow.newPage();
            renderBlocks(body,flow,0);
            flow.finish();
            ConversionSession.check(session);
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(output))){pdf.writeTo(out);}
            ConversionSession.check(session);
            return new Result(flow.pages,String.join("\n",warnings));
        }finally{
            try{flow.finish();}finally{pdf.close();}
        }
    }
    private void configurePage(Element section)throws IOException{
        Element size=child(section,"pgSz"),margins=child(section,"pgMar");
        width=Math.round(clamp(twips(attr(size,"w"),595),216,1440));
        height=Math.round(clamp(twips(attr(size,"h"),842),216,1440));
        left=clamp(twips(attr(margins,"left"),54),0,width*.38f);
        right=clamp(twips(attr(margins,"right"),54),0,width*.38f);
        top=clamp(twips(attr(margins,"top"),54),16,height*.38f);
        bottom=clamp(twips(attr(margins,"bottom"),54),16,height*.38f);
        if(section!=null){
            for(Element e:children(section)){
                if(!attr(e,"type").isEmpty()&&!"default".equals(attr(e,"type")))continue;
                if(is(e,"headerReference"))header=headerText(rels.get(attr(e,"id")));
                else if(is(e,"footerReference"))footer=headerText(rels.get(attr(e,"id")));
            }
            Element cols=child(section,"cols");
            if(number(attr(cols,"num"),1)>1)warnings.add("多栏正文按单栏重排。");
        }
        if(!header.isEmpty())top=Math.max(top,32);
        if(!footer.isEmpty())bottom=Math.max(bottom,32);
    }
    private String headerText(String path)throws IOException{
        if(path==null)return "";
        Document part=pkg.xml(path);
        if(part==null)return "";
        NodeList text=part.getElementsByTagNameNS("*","t");
        StringBuilder out=new StringBuilder();
        for(int i=0;i<text.getLength()&&out.length()<400;i++){
            if(out.length()>0)out.append(' ');
            out.append(text.item(i).getTextContent());
        }
        if(first(part,"drawing")!=null||first(part,"tbl")!=null||first(part,"instrText")!=null)
            warnings.add("页眉页脚仅保留普通文字，不重建图形、表格或动态域。");
        return out.substring(0,Math.min(400,out.length()));
    }
    private void renderBlocks(Element container,Flow flow,int depth)throws IOException{
        if(depth>20)throw new IOException("Word 文档嵌套层级过深");
        for(Element e:children(container)){
            ConversionSession.check(session);
            if(is(e,"p"))flow.paragraph(paragraph(e,flow.contentWidth(),false));
            else if(is(e,"tbl"))table(e,flow);
            else if(is(e,"sdt")||is(e,"sdtContent")||is(e,"customXml")||is(e,"ins"))
                renderBlocks(e,flow,depth+1);
        }
    }

    private static final class Run {
        String font="sans-serif";float size=11;int color=Color.BLACK;
        boolean bold,italic,under,strike,hidden;
        Run copy(){Run r=new Run();r.font=font;r.size=size;r.color=color;r.bold=bold;r.italic=italic;
            r.under=under;r.strike=strike;r.hidden=hidden;return r;}
        void apply(Element prop){
            if(prop==null)return;
            Element fonts=child(prop,"rFonts");
            if(fonts!=null){
                String f=attr(fonts,"eastAsia");
                if(f.isEmpty())f=attr(fonts,"ascii");
                if(f.isEmpty())f=attr(fonts,"hAnsi");
                if(!f.isEmpty())font=f;
            }
            Element s=child(prop,"sz");
            if(s!=null)size=clamp(number(val(s),Math.round(size*2))/2f,5,100);
            String hex=val(child(prop,"color"));
            if(hex.matches("[0-9A-Fa-f]{6}"))color=(int)(0xff000000L|Long.parseLong(hex,16));
            Element b=child(prop,"b"),i=child(prop,"i"),u=child(prop,"u"),d=child(prop,"strike"),v=child(prop,"vanish");
            if(b!=null)bold=on(b);if(i!=null)italic=on(i);
            if(u!=null)under=on(u);if(d!=null)strike=on(d);if(v!=null)hidden=on(v);
        }
        Typeface face(){
            String f=font.toLowerCase(Locale.ROOT);
            String family=font;
            if(f.contains("times")||f.contains("song")||f.contains("宋")||f.contains("serif")&&!f.contains("sans"))family="serif";
            else if(f.contains("courier")||f.contains("mono")||f.contains("consolas"))family="monospace";
            else if(f.contains("hei")||f.contains("黑")||f.contains("yahei")||f.contains("calibri")||
                    f.contains("arial")||f.contains("等线")||f.contains("微软雅黑"))family="sans-serif";
            return Typeface.create(family,(bold?Typeface.BOLD:0)|(italic?Typeface.ITALIC:0));
        }
        void paint(TextPaint p){
            p.setTypeface(face());p.setTextSize(size);p.setColor(color);p.setUnderlineText(under);p.setStrikeThruText(strike);
        }
    }
    private static final class FontSpan extends MetricAffectingSpan {
        final Run r;FontSpan(Run r){this.r=r;}
        @Override public void updateDrawState(TextPaint p){r.paint(p);}
        @Override public void updateMeasureState(TextPaint p){r.paint(p);}
    }
    private static final class InlineImage extends ReplacementSpan {
        final Bitmap image;final int w,h;
        InlineImage(Bitmap b,int w,int h){image=b;this.w=w;this.h=h;}
        @Override public int getSize(Paint p,CharSequence s,int start,int end,Paint.FontMetricsInt fm){
            if(fm!=null){fm.ascent=Math.min(fm.ascent,-h);fm.top=Math.min(fm.top,-h);}
            return w;
        }
        @Override public void draw(Canvas c,CharSequence s,int start,int end,float x,int top,int y,int bottom,Paint p){
            c.drawBitmap(image,null,new RectF(x,y-h,x+w,y),new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG));
        }
    }
    private static final class Props {
        float before=0,after=5,left=0,right=0,first=0,spacing=1.12f;
        Layout.Alignment align=Layout.Alignment.ALIGN_NORMAL;boolean pageBreak=false,justify=false;
        String numId="",level="0";
        void apply(Element p){
            if(p==null)return;
            Element jc=child(p,"jc"),sp=child(p,"spacing"),ind=child(p,"ind");
            if(jc!=null){
                String j=val(jc);justify=j.equals("both")||j.equals("distribute");
                align=j.equals("center")?Layout.Alignment.ALIGN_CENTER:
                    (j.equals("right")||j.equals("end"))?Layout.Alignment.ALIGN_OPPOSITE:Layout.Alignment.ALIGN_NORMAL;
            }
            if(sp!=null){
                before=clamp(twips(attr(sp,"before"),before),0,72);
                after=clamp(twips(attr(sp,"after"),after),0,72);
                String line=attr(sp,"line");
                if(!line.isEmpty()&&("auto".equals(attr(sp,"lineRule"))||attr(sp,"lineRule").isEmpty()))
                    spacing=clamp(number(line,240)/240f,.85f,2.5f);
            }
            if(ind!=null){
                left=clamp(twips(attr(ind,"left"),twips(attr(ind,"start"),left)),0,180);
                right=clamp(twips(attr(ind,"right"),twips(attr(ind,"end"),right)),0,180);
                first=clamp(twips(attr(ind,"firstLine"),first),0,90);
                if(!attr(ind,"hanging").isEmpty())first=0;
            }
            Element pb=child(p,"pageBreakBefore");
            if(pb!=null)pageBreak=on(pb);
            Element num=child(p,"numPr");
            if(num!=null){
                if(child(num,"numId")!=null)numId=val(child(num,"numId"));
                if(child(num,"ilvl")!=null)level=val(child(num,"ilvl"));
            }
        }
    }
    private List<Element> styleChain(String id){
        List<Element> chain=new ArrayList<>();Set<String> seen=new HashSet<>();
        while(id!=null&&!id.isEmpty()&&seen.add(id)&&chain.size()<32){
            Element style=styles.get(id);if(style==null)break;
            chain.add(style);id=val(child(style,"basedOn"));
        }
        Collections.reverse(chain);return chain;
    }
    private String listPrefix(Props props){
        if(props.numId.isEmpty()||"0".equals(props.numId))return "";
        Element abs=abstracts.get(numAbstract.get(props.numId)),lvl=null;
        for(Element e:children(abs))if(is(e,"lvl")&&props.level.equals(attr(e,"ilvl"))){lvl=e;break;}
        String fmt=val(child(lvl,"numFmt"));
        if("bullet".equals(fmt)||fmt.isEmpty())return "•  ";
        int start=number(val(child(lvl,"start")),1);
        String key=props.numId+":"+props.level;
        int value=counters.getOrDefault(key,start-1)+1;
        counters.put(key,value);
        String label=val(child(lvl,"lvlText"));
        if(label.isEmpty())label="%"+(number(props.level,0)+1)+".";
        // Basic single-level numbering, with approximate multilevel labels.
        label=label.replace("%"+(number(props.level,0)+1),String.valueOf(value));
        for(int i=1;i<=9;i++)label=label.replace("%"+i,String.valueOf(counters.getOrDefault(props.numId+":"+(i-1),1)));
        return label+"  ";
    }
    private static final class Paragraph {
        final Props props;final Run base;final List<SpannableStringBuilder> pieces=new ArrayList<>();
        Paragraph(Props p,Run r){props=p;base=r;pieces.add(new SpannableStringBuilder());}
        SpannableStringBuilder current(){return pieces.get(pieces.size()-1);}
        void append(String value,Run run){
            if(run.hidden||value==null||value.isEmpty())return;
            SpannableStringBuilder out=current();int start=out.length();out.append(value);
            out.setSpan(new FontSpan(run.copy()),start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        void pageBreak(){pieces.add(new SpannableStringBuilder());}
    }
    private Paragraph paragraph(Element element,float available,boolean cell)throws IOException{
        Run base=new Run();base.apply(defaults);
        Props props=new Props();props.apply(defaultParagraph);
        Element pPr=child(element,"pPr");
        String id=val(child(pPr,"pStyle"));
        if(id.isEmpty())id=defaultStyle;
        for(Element style:styleChain(id)){base.apply(child(style,"rPr"));props.apply(child(style,"pPr"));}
        props.apply(pPr);base.apply(child(pPr,"rPr"));
        // Limit indentation to preserve usable text width in narrow table cells.
        props.left=Math.min(props.left,available*.25f);
        props.right=Math.min(props.right,available*.25f);
        props.first=Math.min(props.first,available*.20f);
        if(cell){props.before=Math.min(props.before,8);props.after=Math.min(props.after,5);props.pageBreak=false;}
        Paragraph p=new Paragraph(props,base);
        p.append(listPrefix(props),base);
        appendContent(element,p,Math.max(12,available-props.left-props.right),cell,0);
        return p;
    }
    private void appendContent(Element element,Paragraph p,float available,boolean cell,int depth)throws IOException{
        if(depth>24)throw new IOException("Word 文本嵌套层级过深");
        for(Element e:children(element)){
            ConversionSession.check(session);
            if(is(e,"r")){
                Run run=p.base.copy();Element rp=child(e,"rPr");
                for(Element style:styleChain(val(child(rp,"rStyle"))))run.apply(child(style,"rPr"));
                run.apply(rp);
                if(run.hidden)continue;
                for(Element part:children(e)){
                    if(is(part,"t"))p.append(part.getTextContent(),run);
                    else if(is(part,"tab"))p.append("\t",run);
                    else if(is(part,"br")||is(part,"cr")){
                        if("page".equals(attr(part,"type"))&&!cell)p.pageBreak();
                        else p.append("\n",run);
                    }else if(is(part,"noBreakHyphen"))p.append("‑",run);
                    else if(is(part,"softHyphen"))p.append("\u00ad",run);
                    else if(is(part,"drawing")||is(part,"pict"))appendImage(part,p,run,available);
                    else if(is(part,"footnoteReference")||is(part,"endnoteReference"))p.append("[注]",run);
                }
            }else if(is(e,"hyperlink")||is(e,"smartTag")||is(e,"sdt")||is(e,"sdtContent")||
                     is(e,"ins")||is(e,"customXml")||is(e,"fldSimple")||is(e,"moveTo")){
                appendContent(e,p,available,cell,depth+1);
            }
        }
    }
    private void appendImage(Element element,Paragraph p,Run run,float available)throws IOException{
        ConversionSession.check(session);
        Element blip=first(element,"blip");
        String id=attr(blip,"embed");
        if(id.isEmpty())id=attr(first(element,"imagedata"),"id");
        String path=rels.get(id);
        if(path==null||!pkg.has(path)){
            p.append("[无法读取的图片]",run);warnings.add("部分外链或特殊图片无法读取。");return;
        }
        Bitmap b=images.get(path);
        if(!images.containsKey(path)){
            try{
                if(images.size()>=100||imagePixels>=imageBudget)throw new IOException("图片数量或像素超过转换限制");
                byte[] data=pkg.bytes(path,MAX_MEDIA);
                b=ImagePdfConverter.decode(()->new ByteArrayInputStream(data),1800,Math.min(1800000L,imageBudget-imagePixels),0);
                imagePixels+=(long)b.getWidth()*b.getHeight();
            }catch(IOException|RuntimeException e){b=null;}
            images.put(path,b);
        }
        ConversionSession.check(session);
        if(b==null){p.append("[不支持或过大的图片]",run);warnings.add("部分图片格式或尺寸超出支持范围。");return;}
        Element extent=first(element,"extent");
        float w=number(attr(extent,"cx"),0)/12700f,h=number(attr(extent,"cy"),0)/12700f;
        if(w<=0||h<=0){w=b.getWidth()*72f/96f;h=b.getHeight()*72f/96f;}
        float fit=Math.min(1,Math.min(available/Math.max(1,w),(height-top-bottom)*.70f/Math.max(1,h)));
        int iw=Math.max(1,(int)(w*fit)),ih=Math.max(1,(int)(h*fit));
        SpannableStringBuilder out=p.current();int start=out.length();out.append('\ufffc');
        out.setSpan(new InlineImage(b,iw,ih),start,start+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    private StaticLayout layout(Paragraph p,CharSequence text,float available){
        int w=Math.max(8,(int)(available-p.props.left-p.props.right));
        TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);p.base.paint(paint);
        CharSequence content=text.length()==0?" ":text;
        StaticLayout.Builder b=StaticLayout.Builder.obtain(content,0,content.length(),paint,w)
            .setIncludePad(true).setAlignment(p.props.align).setLineSpacing(0,p.props.spacing)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
        if(p.props.first>0)b.setIndents(new int[]{Math.min(w/2,(int)p.props.first),0},null);
        if(p.props.justify)b.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD);
        return b.build();
    }
    private final class Flow {
        final PdfDocument pdf;PdfDocument.Page page;Canvas canvas;float y;int pages;
        Flow(PdfDocument pdf){this.pdf=pdf;}
        float contentWidth(){return width-left-right;}
        float limit(){return height-bottom;}
        float capacity(){return height-top-bottom;}
        void finish(){if(page!=null){pdf.finishPage(page);page=null;canvas=null;}}
        void newPage()throws IOException{
            ConversionSession.check(session);
            finish();if(pages>=300)throw new IOException("Word 转换超过 300 页，请拆分文档");
            page=pdf.startPage(new PdfDocument.PageInfo.Builder(width,height,++pages).create());
            canvas=page.getCanvas();y=top;canvas.drawColor(Color.WHITE);
            if(!header.isEmpty())edgeText(header,Math.max(3,top-25));
            if(!footer.isEmpty())edgeText(footer,height-bottom+7);
        }
        void edgeText(String text,float at){
            TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);paint.setTextSize(9);paint.setColor(0xff555555);
            StaticLayout l=StaticLayout.Builder.obtain(text,0,text.length(),paint,Math.max(8,(int)contentWidth()))
                .setMaxLines(1).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build();
            int save=canvas.save();canvas.translate(left,at);l.draw(canvas);canvas.restoreToCount(save);
        }
        void space(float n){y=Math.min(limit(),y+n);}
        void ensure(float n)throws IOException{if(y+n>limit()&&y>top+.01f)newPage();}
        void paragraph(Paragraph p)throws IOException{
            if(p.props.pageBreak&&y>top+.01f)newPage();
            space(p.props.before);
            for(int part=0;part<p.pieces.size();part++){
                ConversionSession.check(session);
                if(part>0)newPage();
                if(p.pieces.size()>1&&p.pieces.get(part).length()==0)continue;
                StaticLayout l=layout(p,p.pieces.get(part),contentWidth());
                int start=0;
                while(start<l.getLineCount()){
                    ConversionSession.check(session);
                    int first=l.getLineTop(start),end=start+1;
                    float minHeight=l.getLineTop(end)-first;
                    ensure(minHeight);
                    while(end<l.getLineCount()&&y+l.getLineTop(end+1)-first<=limit())end++;
                    float h=l.getLineTop(end)-first;
                    // Extreme line spacing / unusually large inline glyphs are scaled instead of looping.
                    float scale=Math.min(1,capacity()/Math.max(1,h));
                    int save=canvas.save();
                    canvas.clipRect(left,y,width-right,y+h*scale);
                    canvas.translate(left+p.props.left,y);
                    canvas.scale(scale,scale);canvas.translate(0,-first);l.draw(canvas);
                    canvas.restoreToCount(save);
                    y+=h*scale;start=end;
                    if(start<l.getLineCount())newPage();
                }
            }
            space(p.props.after);
        }
    }
    private static final class Cell {
        final List<Paragraph> paragraphs=new ArrayList<>();
        final List<StaticLayout> layouts=new ArrayList<>();
        final List<Float> positions=new ArrayList<>();
        float width,height=8;
        int background=Color.WHITE;
    }
    private void table(Element table,Flow flow)throws IOException{
        List<Integer> grid=new ArrayList<>();float gridTotal=0;
        for(Element e:children(child(table,"tblGrid")))if(is(e,"gridCol")){
            int w=Math.max(1,number(attr(e,"w"),1));grid.add(w);gridTotal+=w;
        }
        for(Element row:children(table)){
            ConversionSession.check(session);
            if(!is(row,"tr"))continue;
            List<Element> elements=new ArrayList<>();
            for(Element e:children(row))if(is(e,"tc"))elements.add(e);
            if(elements.isEmpty())continue;
            if(elements.size()>40)throw new IOException("Word 表格列数超过 40");
            List<Cell> cells=new ArrayList<>();float rowHeight=0;
            int col=0;float total=0;
            for(Element e:elements){
                Cell cell=new Cell();Element pr=child(e,"tcPr");
                int span=Math.min(40,Math.max(1,number(val(child(pr,"gridSpan")),1)));
                float ratio=0;
                for(int j=0;j<span&&col+j<grid.size();j++)ratio+=grid.get(col+j);
                col+=span;
                cell.width=gridTotal>0&&ratio>0?flow.contentWidth()*ratio/gridTotal:flow.contentWidth()/elements.size();
                total+=cell.width;
                String fill=attr(child(pr,"shd"),"fill");
                if(fill.matches("[0-9A-Fa-f]{6}"))cell.background=(int)(0xff000000L|Long.parseLong(fill,16));
                cells.add(cell);
            }
            for(int i=0;i<cells.size();i++){
                Cell cell=cells.get(i);cell.width=cell.width*flow.contentWidth()/total;
                Element element=elements.get(i);
                if(first(element,"tbl")!=null||first(element,"vMerge")!=null)
                    warnings.add("嵌套表格与纵向合并单元格采用简化排版。");
                NodeList paragraphs=element.getElementsByTagNameNS("*","p");
                for(int j=0;j<paragraphs.getLength();j++){
                    Paragraph p=paragraph((Element)paragraphs.item(j),Math.max(10,cell.width-8),true);
                    cell.paragraphs.add(p);
                    for(CharSequence text:p.pieces){
                        StaticLayout l=layout(p,text,Math.max(10,cell.width-8));
                        cell.height+=p.props.before;cell.positions.add(cell.height-4);
                        cell.layouts.add(l);cell.height+=l.getHeight()+p.props.after;
                    }
                }
                rowHeight=Math.max(rowHeight,cell.height);
            }
            if(rowHeight>flow.capacity()||cells.stream().anyMatch(c->c.width<24)){
                warnings.add("过高或过窄的表格行按单元格顺序重排，避免裁掉文字。");
                for(Cell cell:cells)for(Paragraph p:cell.paragraphs)flow.paragraph(p);
                continue;
            }
            flow.ensure(rowHeight);float x=left;
            for(Cell cell:cells){
                RectF rect=new RectF(x,flow.y,x+cell.width,flow.y+rowHeight);
                linePaint.setStyle(Paint.Style.FILL);linePaint.setColor(cell.background);
                flow.canvas.drawRect(rect,linePaint);
                int save=flow.canvas.save();flow.canvas.clipRect(rect);
                int k=0;
                for(Paragraph p:cell.paragraphs)for(int j=0;j<p.pieces.size();j++){
                    int nested=flow.canvas.save();
                    flow.canvas.translate(x+4+p.props.left,flow.y+cell.positions.get(k));
                    cell.layouts.get(k++).draw(flow.canvas);flow.canvas.restoreToCount(nested);
                }
                flow.canvas.restoreToCount(save);
                linePaint.setStyle(Paint.Style.STROKE);linePaint.setColor(0xffaab2bf);linePaint.setStrokeWidth(.6f);
                flow.canvas.drawRect(rect,linePaint);x+=cell.width;
            }
            flow.y+=rowHeight;
        }
        flow.space(6);
    }
}
