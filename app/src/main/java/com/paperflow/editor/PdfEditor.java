package com.paperflow.editor;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Typeface;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser;
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.common.PDStream;
import com.tom_roush.pdfbox.pdmodel.font.PDFont;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.pdmodel.font.PDType3Font;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDTextState;
import com.tom_roush.pdfbox.rendering.ImageType;
import com.tom_roush.pdfbox.rendering.PDFRenderer;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import com.tom_roush.pdfbox.util.Matrix;

import java.io.*;
import java.util.*;

/** All calls are confined to the activity's single PDF worker. */
final class PdfEditor implements Closeable {
    interface Change { int apply() throws Exception; }
    static final class Rendered {
        final Bitmap bitmap;
        final List<TextRun> runs;
        final String textWarning;
        final List<ImageItem> images;
        final ImageItem selectedImage;
        final Bitmap imageBitmap;
        Rendered(Bitmap b,List<TextRun> r,String warning,List<ImageItem> images,
                 ImageItem selectedImage,Bitmap imageBitmap){
            bitmap=b;runs=r;textWarning=warning;this.images=images;
            this.selectedImage=selectedImage;this.imageBitmap=imageBitmap;
        }
        void recycle(){
            bitmap.recycle();
            if(imageBitmap!=null)imageBitmap.recycle();
        }
    }
    static final class TextRun {
        final int ordinal;
        final Map<Integer,Float> shifts=new LinkedHashMap<>();
        final String text;
        final RectF bounds;
        final float baselineX, baselineY, fontSize, adjustment;
        TextRun(int o, String t, RectF b, float x, float y, float s, float a) {
            ordinal=o; shifts.put(o,a); text=t; bounds=b; baselineX=x; baselineY=y;
            fontSize=s; adjustment=a;
        }
    }
    private static final class Snapshot {
        final File file;
        final int page;
        Snapshot(File f,int p){file=f;page=p;}
    }
    private final File cache;
    private PDDocument doc;
    private final Deque<Snapshot> undo=new ArrayDeque<>(), redo=new ArrayDeque<>();
    private static final int HISTORY_LIMIT=6;

    PdfEditor(Context context) { cache=context.getCacheDir(); }
    private MemoryUsageSetting memory() {
        return MemoryUsageSetting.setupMixed(24L*1024*1024).setTempDir(cache);
    }
    void open(InputStream input) throws IOException {
        PDDocument candidate=PDDocument.load(input,memory());
        if(candidate.getNumberOfPages()==0) {
            candidate.close(); throw new IOException("PDF 没有页面");
        }
        swapDocument(candidate);
        clear(undo);clear(redo);
    }
    int count(){return doc==null?0:doc.getNumberOfPages();}
    boolean editable(){return doc!=null && doc.getCurrentAccessPermission().canModify()
            && doc.getCurrentAccessPermission().canAssembleDocument();}
    boolean canUndo(){return !undo.isEmpty();}
    boolean canRedo(){return !redo.isEmpty();}
    private PDPage page(int i){return doc.getPage(i);}
    private Snapshot snapshot(int p) throws IOException {
        File f=File.createTempFile("paperflow-history-",".pdf",cache);
        try { doc.save(f); return new Snapshot(f,p); }
        catch(IOException|RuntimeException|OutOfMemoryError e){f.delete();throw e;}
    }
    private void restore(Snapshot s) throws IOException {
        PDDocument restored=PDDocument.load(s.file,memory());
        swapDocument(restored);
    }
    private void swapDocument(PDDocument next){
        PDDocument previous=doc;
        doc=next;
        if(previous!=null)try{previous.close();}catch(IOException ignored){}
    }
    private void clear(Deque<Snapshot> stack){
        while(!stack.isEmpty()) stack.removeFirst().file.delete();
    }
    private void push(Deque<Snapshot> stack, Snapshot s){
        stack.addLast(s);
        while(stack.size()>HISTORY_LIMIT) stack.removeFirst().file.delete();
    }
    int change(int current, Change c) throws Exception {
        if(!editable()) throw new IOException("此 PDF 不允许修改");
        Snapshot before=snapshot(current);
        try {
            int next=c.apply();
            push(undo,before); clear(redo);
            return PageMath.index(next,count());
        } catch(Exception|OutOfMemoryError e) {
            try {
                restore(before);
            } catch(Exception|OutOfMemoryError restoreError) {
                e.addSuppressed(restoreError);
                // Do not expose a partly edited document after a failed rollback.
                swapDocument(null);clear(undo);clear(redo);
                // Keep the last good snapshot for recovery instead of deleting it.
                throw new IOException("编辑失败且无法恢复。请重新打开原 PDF。临时恢复副本："+before.file.getName(),e);
            }
            before.file.delete();
            throw e;
        }
    }
    int undo(int current) throws IOException {return travel(current,undo,redo);}
    int redo(int current) throws IOException {return travel(current,redo,undo);}
    private int travel(int current,Deque<Snapshot> from,Deque<Snapshot> to) throws IOException {
        if(from.isEmpty())return current;
        Snapshot now=snapshot(current), target=from.peekLast();
        try {restore(target);}
        catch(IOException|RuntimeException|OutOfMemoryError e){now.file.delete();throw e;}
        from.removeLast();target.file.delete();push(to,now);
        return PageMath.index(target.page,count());
    }
    File exportTemp() throws IOException {
        File f=File.createTempFile("paperflow-export-",".pdf",cache);
        try {doc.save(f);return f;}
        catch(IOException|RuntimeException|OutOfMemoryError e){f.delete();throw e;}
    }
    Rendered render(int i,boolean extract) throws IOException {
        return render(i,extract,false,null);
    }
    Rendered render(int i,boolean extract,boolean collectImages,String selectedId) throws IOException {
        PDPage p=page(i);
        PDRectangle c=p.getCropBox();
        float width=c.getWidth(),height=c.getHeight();
        float largest=Math.max(width,height);
        if(!Float.isFinite(width)||!Float.isFinite(height)||width<=0||height<=0)
            throw new IOException("页面尺寸无效");
        float scale=Math.min(3f,2200f/largest);
        List<ImageItem> images=collectImages?images(i):Collections.emptyList();
        ImageItem selected=null;
        if(selectedId!=null)for(ImageItem item:images)
            if(selectedId.equals(item.id)){selected=item;break;}
        Bitmap imageBitmap=null,bitmap=null;
        try{
            if(selected!=null){
                // Render without just the selected stamp. Its actual pixels are drawn
                // by PdfCanvas, so moving it reveals the original page without ghosts.
                List<com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation> visible=new ArrayList<>();
                for(com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation a:p.getAnnotations()){
                    COSDictionary d=a.getCOSObject();
                    if(selected.id.equals(d.getString(PF_IMAGE))){
                        imageBitmap=imageObject(d).getImage();
                    }else visible.add(a);
                }
                if(imageBitmap==null)throw new IOException("无法读取选中的图片");
                COSDictionary pd=p.getCOSObject();
                COSBase original=pd.getItem(COSName.ANNOTS);
                try{
                    p.setAnnotations(visible);
                    bitmap=new PDFRenderer(doc).renderImage(i,scale,ImageType.RGB);
                }finally{
                    // Restore the exact original COS entry, even if rendering fails.
                    if(original==null)pd.removeItem(COSName.ANNOTS);
                    else pd.setItem(COSName.ANNOTS,original);
                }
            }else bitmap=new PDFRenderer(doc).renderImage(i,scale,ImageType.RGB);
            List<TextRun> runs=Collections.emptyList();
            String warning=null;
            if(extract){
                if(PageMath.rotation(p.getRotation())!=0)warning="请先将页面旋转至正常方向，再识别原文";
                else {
                    try {
                        RunStripper stripper=new RunStripper(c.getWidth(),c.getHeight());
                        stripper.setStartPage(i+1);stripper.setEndPage(i+1);
                        stripper.getText(doc);
                        runs=groupLines(stripper.runs,c.getWidth(),c.getHeight());
                        if(runs.isEmpty())warning="没有可安全编辑的普通文本；扫描件、复杂字形及嵌套对象暂不支持";
                    } catch(Exception e){warning="原文识别失败，仍可使用其他编辑工具";}
                }
            }
            return new Rendered(bitmap,runs,warning,images,selected,imageBitmap);
        }catch(IOException|RuntimeException|OutOfMemoryError e){
            if(bitmap!=null)bitmap.recycle();
            if(imageBitmap!=null)imageBitmap.recycle();
            throw e;
        }
    }
    static List<TextRun> groupLines(List<TextRun> raw,float w,float h){
        List<TextRun> sorted=new ArrayList<>(raw), out=new ArrayList<>();
        sorted.sort(Comparator.comparingDouble((TextRun r)->r.baselineY).thenComparingDouble(r->r.baselineX));
        while(!sorted.isEmpty()){
            TextRun first=sorted.remove(0);
            List<TextRun> line=new ArrayList<>();line.add(first);
            for(Iterator<TextRun> it=sorted.iterator();it.hasNext();){
                TextRun r=it.next();
                if(Math.abs(r.baselineY-first.baselineY)*h<=Math.max(1.5f,first.fontSize*.25f)
                    &&Math.abs(r.fontSize-first.fontSize)<=Math.max(.15f,first.fontSize*.06f)){
                    line.add(r);it.remove();
                }
            }
            line.sort(Comparator.comparingDouble(r->r.bounds.left));
            TextRun current=line.get(0);
            for(int k=1;k<line.size();k++){
                TextRun r=line.get(k);
                float gap=(r.bounds.left-current.bounds.right)*w;
                if(gap>current.fontSize*1.8f||gap< -current.fontSize*.5f){out.add(current);current=r;continue;}
                RectF b=new RectF(current.bounds);b.union(r.bounds);
                String separator=gap>current.fontSize*.22f?" ":"";
                TextRun merged=new TextRun(current.ordinal,current.text+separator+r.text,b,
                    current.baselineX,current.baselineY,current.fontSize,current.adjustment);
                merged.shifts.putAll(current.shifts);merged.shifts.putAll(r.shifts);current=merged;
            }
            out.add(current);
        }
        return out;
    }
    int rotate(int i,int angle){
        PDPage p=page(i);p.setRotation(PageMath.rotation(p.getRotation()+angle));return i;
    }
    int delete(int i)throws IOException{
        if(count()<=1)throw new IOException("至少保留一页");
        doc.removePage(i);return Math.min(i,count()-1);
    }
    int duplicate(int i)throws IOException{
        PDPage source=page(i);
        PDPage copy=doc.importPage(source);
        if(source.getResources()!=null)
            copy.setResources(new PDResources(new COSDictionary(source.getResources().getCOSObject())));
        copy.setMediaBox(source.getMediaBox());
        copy.setCropBox(source.getCropBox());
        copy.setRotation(source.getRotation());
        List<com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation> annotations=new ArrayList<>();
        for(com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation a:source.getAnnotations()){
            COSDictionary cloned=new COSDictionary(a.getCOSObject());
            cloned.removeItem(COSName.P);
            annotations.add(com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation.createAnnotation(cloned));
        }
        copy.setAnnotations(annotations);
        // Import appends. Move the imported page immediately after the original.
        if(i<count()-2){doc.getPages().remove(copy);doc.getPages().insertAfter(copy,source);}
        return i+1;
    }
    int move(int i,int to){
        to=PageMath.index(to,count());
        if(i==to)return i;
        PDPage moving=page(i), anchor=page(to);
        // Preserve inherited values before removing a page from its original tree.
        moving.setMediaBox(moving.getMediaBox());
        moving.setCropBox(moving.getCropBox());
        moving.setRotation(moving.getRotation());
        if(moving.getResources()!=null)moving.setResources(moving.getResources());
        PDPageTree tree=doc.getPages();
        tree.remove(moving);
        if(to<i)tree.insertBefore(moving,anchor);else tree.insertAfter(moving,anchor);
        return to;
    }
    int crop(int i,RectF rect)throws IOException{
        PDPage p=page(i);PDRectangle c=p.getCropBox();
        float[] a=PageMath.toPdf(rect.left,rect.top,c.getLowerLeftX(),c.getLowerLeftY(),
            c.getWidth(),c.getHeight(),p.getRotation());
        float[] b=PageMath.toPdf(rect.right,rect.bottom,c.getLowerLeftX(),c.getLowerLeftY(),
            c.getWidth(),c.getHeight(),p.getRotation());
        float w=Math.abs(a[0]-b[0]),h=Math.abs(a[1]-b[1]);
        if(w<8||h<8)throw new IOException("裁剪区域太小");
        p.setCropBox(new PDRectangle(Math.min(a[0],b[0]),Math.min(a[1],b[1]),w,h));
        return i;
    }
    /** Draw in rotated visual coordinates with a bottom-left origin. */
    private static final class Visual {
        final float w,h;
        final Matrix matrix;
        Visual(PDPage p){
            PDRectangle c=p.getCropBox();float x=c.getLowerLeftX(),y=c.getLowerLeftY();
            float cw=c.getWidth(),ch=c.getHeight();int r=PageMath.rotation(p.getRotation());
            w=PageMath.visualWidth(cw,ch,r);h=PageMath.visualHeight(cw,ch,r);
            switch(r){
                case 90:matrix=new Matrix(0,1,-1,0,x+cw,y);break;
                case 180:matrix=new Matrix(-1,0,0,-1,x+cw,y+ch);break;
                case 270:matrix=new Matrix(0,-1,1,0,x,y+ch);break;
                default:matrix=new Matrix(1,0,0,1,x,y);
            }
        }
        float x(float u){return u*w;}
        float y(float v){return (1-v)*h;}
    }
    private PDPageContentStream append(PDPage p)throws IOException{
        return new PDPageContentStream(doc,p,PDPageContentStream.AppendMode.APPEND,true,true);
    }
    private static void ink(PDPageContentStream cs,int color,boolean stroke)throws IOException{
        float r=((color>>16)&255)/255f,g=((color>>8)&255)/255f,b=(color&255)/255f;
        if(stroke)cs.setStrokingColor(r,g,b);else cs.setNonStrokingColor(r,g,b);
    }
    int shape(int i,String kind,List<float[]> points,int color,float width)throws IOException{
        if(points.size()<2)return i;
        PDPage p=page(i);Visual v=new Visual(p);
        try(PDPageContentStream cs=append(p)){
            cs.saveGraphicsState();cs.transform(v.matrix);ink(cs,color,true);
            cs.setLineWidth(width);cs.setLineCapStyle(1);cs.setLineJoinStyle(1);
            float[] a=points.get(0),b=points.get(points.size()-1);
            if("rect".equals(kind)){
                cs.addRect(v.x(Math.min(a[0],b[0])),v.y(Math.max(a[1],b[1])),
                    Math.abs(a[0]-b[0])*v.w,Math.abs(a[1]-b[1])*v.h);
            }else{
                cs.moveTo(v.x(a[0]),v.y(a[1]));
                if("line".equals(kind))cs.lineTo(v.x(b[0]),v.y(b[1]));
                else for(int k=1;k<points.size();k++)
                    cs.lineTo(v.x(points.get(k)[0]),v.y(points.get(k)[1]));
            }
            cs.stroke();cs.restoreGraphicsState();
        }
        return i;
    }
    static final class ImageItem {
        final String id; final RectF area; final float angle;
        ImageItem(String id,RectF area,float angle){this.id=id;this.area=area;this.angle=angle;}
    }
    private static final COSName PF_IMAGE=COSName.getPDFName("PaperFlowImage");
    private static final COSName PF_AREA=COSName.getPDFName("PaperFlowArea");
    private static final COSName PF_ANGLE=COSName.getPDFName("PaperFlowAngle");
    private static final COSName PF_GEOMETRY=COSName.getPDFName("PaperFlowGeometry");
    private static final COSName PF_DATA=COSName.getPDFName("PaperFlowData");
    private static float[] numbers(COSBase raw,int length){
        if(!(raw instanceof COSArray)||((COSArray)raw).size()!=length)return null;
        COSArray array=(COSArray)raw;float[] n=new float[length];
        for(int k=0;k<length;k++){
            COSBase v=array.getObject(k);
            if(!(v instanceof COSNumber))return null;
            n[k]=((COSNumber)v).floatValue();if(!Float.isFinite(n[k]))return null;
        }
        return n;
    }
    private static com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject imageObject(COSDictionary d)throws IOException{
        COSBase raw=d.getDictionaryObject(PF_DATA);
        if(!(raw instanceof COSStream))throw new IOException("图片数据缺失");
        return new com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject(new PDStream((COSStream)raw),null);
    }
    List<ImageItem> images(int i)throws IOException{
        List<ImageItem> list=new ArrayList<>();
        PDPage p=page(i);PDRectangle crop=p.getCropBox();Visual v=new Visual(p);
        int rot=PageMath.rotation(p.getRotation());
        for(com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation a:p.getAnnotations()){
            COSDictionary d=a.getCOSObject();String id=d.getString(PF_IMAGE);
            if(id==null||!(d.getDictionaryObject(PF_DATA) instanceof COSStream))continue;
            float[] ar=numbers(d.getDictionaryObject(PF_AREA),4);
            if(ar==null)continue;
            RectF bounds=new RectF(ar[0],ar[1],ar[2],ar[3]);
            float angle=d.getFloat(PF_ANGLE,0);
            float[] n=numbers(d.getDictionaryObject(PF_GEOMETRY),5);
            if(n!=null){
                float x=(n[0]-crop.getLowerLeftX())/crop.getWidth(),y=(n[1]-crop.getLowerLeftY())/crop.getHeight();
                float u=x,z=1-y;
                if(rot==90){u=y;z=x;}else if(rot==180){u=1-x;z=y;}else if(rot==270){u=1-y;z=1-x;}
                float hw=n[2]/v.w/2,hh=n[3]/v.h/2;
                bounds=new RectF(u-hw,z-hh,u+hw,z+hh);angle=n[4]+rot;
            }
            if(bounds.width()<=0||bounds.height()<=0||!Float.isFinite(bounds.width())||
                !Float.isFinite(bounds.height())||!Float.isFinite(angle)||
                !Float.isFinite(bounds.centerX())||!Float.isFinite(bounds.centerY()))continue;
            list.add(new ImageItem(id,bounds,ImageTransform.normalize(angle)));
        }
        return list;
    }
    int image(int i,Bitmap bitmap,RectF area)throws IOException{
        return image(i,bitmap,area,UUID.randomUUID().toString());
    }
    int image(int i,Bitmap bitmap,RectF area,String id)throws IOException{
        Visual v=new Visual(page(i));
        float factor=Math.min(area.width()*v.w/bitmap.getWidth(),area.height()*v.h/bitmap.getHeight());
        float w=bitmap.getWidth()*factor/v.w,h=bitmap.getHeight()*factor/v.h;
        RectF fit=new RectF(area.centerX()-w/2,area.centerY()-h/2,area.centerX()+w/2,area.centerY()+h/2);
        com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationRubberStamp a=
            new com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationRubberStamp();
        a.getCOSObject().setString(PF_IMAGE,id);
        a.getCOSObject().setItem(PF_DATA,LosslessFactory.createFromImage(doc,bitmap).getCOSObject());
        a.setPrinted(true);
        List<com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation> annotations=page(i).getAnnotations();
        annotations.add(a);page(i).setAnnotations(annotations);
        updateImage(i,a,fit,0);return i;
    }
    int editImage(int i,String id,RectF area,float angle,boolean delete)throws IOException{
        List<com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation> list=page(i).getAnnotations();
        for(int k=0;k<list.size();k++){
            com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation a=list.get(k);
            if(id.equals(a.getCOSObject().getString(PF_IMAGE))){
                if(delete){list.remove(k);page(i).setAnnotations(list);}else updateImage(i,a,area,angle);return i;
            }
        }
        throw new IOException("图片已改变，请重新选择");
    }
    private void updateImage(int i,com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation a,
            RectF area,float angle)throws IOException{
        PDPage p=page(i);Visual v=new Visual(p);
        float w=area.width()*v.w,h=area.height()*v.h;
        if(!Float.isFinite(w)||!Float.isFinite(h)||w<=0||h<=0||
            !Float.isFinite(area.centerX())||!Float.isFinite(area.centerY())||!Float.isFinite(angle))
            throw new IOException("图片尺寸或位置无效");
        float theta=(float)Math.toRadians(-angle+PageMath.rotation(p.getRotation()));
        float co=(float)Math.cos(theta),si=(float)Math.sin(theta);
        float bw=Math.abs(co)*w+Math.abs(si)*h,bh=Math.abs(si)*w+Math.abs(co)*h;
        float[] center=PageMath.toPdf(area.centerX(),area.centerY(),p.getCropBox().getLowerLeftX(),
            p.getCropBox().getLowerLeftY(),p.getCropBox().getWidth(),p.getCropBox().getHeight(),p.getRotation());
        a.setRectangle(new PDRectangle(center[0]-bw/2,center[1]-bh/2,bw,bh));
        COSDictionary d=a.getCOSObject();COSArray ar=new COSArray();
        for(float n:new float[]{area.left,area.top,area.right,area.bottom})ar.add(new COSFloat(n));
        d.setItem(PF_AREA,ar);d.setFloat(PF_ANGLE,angle);
        COSArray geometry=new COSArray();
        for(float n:new float[]{center[0],center[1],w,h,angle-PageMath.rotation(p.getRotation())})geometry.add(new COSFloat(n));
        d.setItem(PF_GEOMETRY,geometry);
        com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject image=imageObject(d);
        com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream ap=
            new com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream(doc);
        ap.setResources(new PDResources());ap.setBBox(new PDRectangle(bw,bh));
        try(PDPageContentStream cs=new PDPageContentStream(doc,ap)){
            cs.transform(new Matrix(co,si,-si,co,bw/2,bh/2));
            cs.drawImage(image,-w/2,-h/2,w,h);
        }
        com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary appearance=
            new com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary();
        appearance.setNormalAppearance(ap);a.setAppearance(appearance);
    }
    int text(int i,float u,float baselineV,String text,float size,int color)throws IOException{
        PDPage p=page(i);Visual v=new Visual(p);
        try(PDPageContentStream cs=append(p)){
            cs.saveGraphicsState();cs.transform(v.matrix);ink(cs,color,false);
            float y=v.y(baselineV);
            for(String line:text.replace("\r","").split("\n",-1)){
                if(!line.isEmpty()){
                    if(y-size*.25f<0||y+size*.85f>v.h+1f||
                        v.x(u)+lineWidth(line,size)>v.w+1f)
                        throw new IOException("文字超出页面边缘，请调整位置或减小字号");
                    drawLine(cs,line,v.x(u),y,size);
                }
                y-=size*1.3f;
            }
            cs.restoreGraphicsState();
        }
        return i;
    }
    private static float lineWidth(String line,float size)throws IOException{
        try{return PDType1Font.HELVETICA.getStringWidth(line)*size/1000f;}
        catch(IllegalArgumentException|IOException e){
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
            p.setTextSize(size*4f);
            return p.measureText(line)/4f;
        }
    }
    private static void drawLine(PDPageContentStream cs,String line,float x,float y,float size)
            throws IOException{
        PDFont font=PDType1Font.HELVETICA;
        boolean encodable=true;
        try {font.encode(line);}catch(IllegalArgumentException|IOException e){encodable=false;}
        if(encodable){
            cs.beginText();cs.setFont(font,size);cs.newLineAtOffset(x,y);
            cs.showText(line);cs.endText();
        }else{
            // Android system glyph outlines: no bundled fonts and no rasterized page.
            // Unicode fallback is vector artwork, not searchable PDF text.
            Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
            paint.setTextSize(size*4f);
            Path path=new Path();paint.getTextPath(line,0,line.length(),0,0,path);
            PathMeasure pm=new PathMeasure(path,true);
            float[] pos=new float[2];boolean hasContour=false;
            do{
                float length=pm.getLength();
                if(length<=0||!pm.getPosTan(0,pos,null))continue;
                cs.moveTo(x+pos[0]/4f,y-pos[1]/4f);
                int steps=Math.max(2,Math.min(3000,(int)Math.ceil(length/1.6f)));
                for(int k=1;k<=steps;k++){
                    if(pm.getPosTan(length*k/steps,pos,null))
                        cs.lineTo(x+pos[0]/4f,y-pos[1]/4f);
                }
                cs.closePath();hasContour=true;
            }while(pm.nextContour());
            if(!hasContour)throw new IOException("系统字体无法绘制这段文字");
            cs.fillEvenOdd();
        }
    }
    /** Replace the selected top-level Tj/TJ with a numeric-only TJ, preserving
     *  its text-matrix advance. Never mask the original with a white rectangle. */
    int replace(int i,TextRun run,String replacement,int color)throws IOException{
        PDPage p=page(i);Visual v=new Visual(p);
        if(replacement.equals(run.text))return i;
        final float size=run.fontSize;
        final float x=v.x(run.baselineX),y=v.y(run.baselineY);
        float horizontal=1f;
        if(!replacement.isEmpty()){
            if(replacement.indexOf('\n')>=0||replacement.indexOf('\r')>=0)
                throw new IOException("原文按整行编辑，请不要手动插入换行");
            // Preserve the original baseline and vertical font size. Calibrate the
            // replacement's width against the selected line, not a guessed font.
            float originalWidth=v.x(run.bounds.right)-x;
            float available=Math.min(originalWidth,v.w-x);
            if(x<-.5f||y<-.5f||y>v.h+.5f||!Float.isFinite(size)||size<=0)
                throw new IOException("原文位置或字号无法识别，请重新选择文字");
            try{
                horizontal=OriginalTextFit.horizontalScale(originalWidth,lineWidth(run.text,size),
                    lineWidth(replacement,size),available);
            }catch(IllegalArgumentException e){throw new IOException(e.getMessage(),e);}
        }
        PDFStreamParser parser=new PDFStreamParser(p);parser.parse();
        List<Object> result=new ArrayList<>(), operands=new ArrayList<>();
        int ordinal=0,found=0;
        for(Object token:parser.getTokens()){
            if(token instanceof Operator){
                Operator op=(Operator)token;String name=op.getName();
                if(("Tj".equals(name)||"TJ".equals(name))&&run.shifts.containsKey(ordinal++)){
                    COSArray shift=new COSArray();shift.add(new COSFloat(run.shifts.get(ordinal-1)));
                    result.add(shift);result.add(Operator.getOperator("TJ"));found++;
                }else{result.addAll(operands);result.add(op);}
                operands.clear();
            }else operands.add(token);
        }
        result.addAll(operands);
        if(found!=run.shifts.size())throw new IOException("原文已改变，请重新选择");
        PDStream stream=new PDStream(doc);
        try(OutputStream out=stream.createOutputStream(COSName.FLATE_DECODE)){
            new ContentStreamWriter(out).writeTokens(result);
        }
        p.setContents(stream);
        if(!replacement.isEmpty()){
            try(PDPageContentStream cs=append(p)){
                cs.saveGraphicsState();cs.transform(v.matrix);ink(cs,color,false);
                // Do not run the new-text margin heuristic on an existing line.
                // The measured line width is already bounded above; the PDF crop
                // box clips any glyph overhang at the page edge.
                cs.transform(new Matrix(horizontal,0,0,1,x,y));
                drawLine(cs,replacement,0,0,size);
                cs.restoreGraphicsState();
            }
        }
        return i;
    }
    private static final class RunStripper extends PDFTextStripper{
        final float w,h;
        final List<TextRun> runs=new ArrayList<>();
        int depth=0,ordinal=0;
        List<TextPosition> capture;
        RunStripper(float w,float h)throws IOException{this.w=w;this.h=h;}
        @Override protected void processTextPosition(TextPosition pos){
            if(capture!=null)capture.add(pos);
            super.processTextPosition(pos);
        }
        @Override protected void processOperator(Operator op,List<COSBase> operands)throws IOException{
            boolean top=depth==0;
            boolean target=top&&("Tj".equals(op.getName())||"TJ".equals(op.getName()));
            int index=target?ordinal++:-1;
            Matrix m=target?getTextMatrix():null;
            float x=0,y=0,a=0,b=0,denom=0;
            boolean eligible=false;
            if(m!=null){
                PDTextState state=getGraphicsState().getTextState();
                PDFont f=state.getFont();
                denom=state.getFontSize()*state.getHorizontalScaling()/100f;
                x=m.getTranslateX();y=m.getTranslateY();a=m.getScaleX();b=m.getShearY();
                eligible=f!=null&&!(f instanceof PDType3Font)&&!f.isVertical()&&Math.abs(denom)>0.0001f
                    &&a*a+b*b>0.00001f&&!state.getRenderingMode().isClip()
                    &&(state.getRenderingMode().isFill()||state.getRenderingMode().isStroke());
            }
            if(eligible)capture=new ArrayList<>();
            depth++;
            try{super.processOperator(op,operands);}
            finally{
                depth--;
                if(eligible){
                    List<TextPosition> positions=capture;capture=null;
                    Matrix after=getTextMatrix();
                    if(after!=null&&positions!=null&&!positions.isEmpty()){
                        float advance=((after.getTranslateX()-x)*a+
                            (after.getTranslateY()-y)*b)/(a*a+b*b);
                        float shift=-1000f*advance/denom;
                        addRun(index,positions,shift);
                    }
                }
            }
        }
        void addRun(int index,List<TextPosition> ps,float shift){
            if(!Float.isFinite(shift))return;
            StringBuilder text=new StringBuilder();RectF bounds=null;
            TextPosition first=ps.get(0);
            for(TextPosition p:ps){
                if(Math.abs(p.getDir())>0.1f||Math.abs(p.getY()-first.getY())>
                    Math.max(2f,first.getHeight()))return;
                String u=p.getUnicode();if(u==null||u.indexOf('\uFFFD')>=0)return;
                text.append(u);
                RectF r=new RectF(p.getX()/w,(p.getY()-Math.max(2,p.getHeight()))/h,
                    (p.getX()+Math.max(0.5f,p.getWidth()))/w,(p.getY()+2)/h);
                if(bounds==null)bounds=r;else bounds.union(r);
            }
            if(text.toString().trim().isEmpty()||bounds==null||bounds.width()<=0||
                bounds.height()<=0||bounds.left<-.02||bounds.top<-.02||
                bounds.right>1.02||bounds.bottom>1.02)return;
            // TextPosition's rendering matrix includes the text and page transforms.
            // Its vertical scale retains fractional sizes and is independent of
            // horizontal character stretching, unlike the rounded point-size field.
            Matrix tm=first.getTextMatrix();
            float size=OriginalTextFit.effectiveSize(tm.getScaleY(),tm.getShearX(),first.getFontSizeInPt());
            if(!Float.isFinite(size)||size<=0)return;
            runs.add(new TextRun(index,text.toString(),bounds,first.getX()/w,
                first.getY()/h,size,shift));
        }
    }
    @Override public void close()throws IOException{
        clear(undo);clear(redo);if(doc!=null){doc.close();doc=null;}
    }
}
