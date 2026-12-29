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
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font;
import com.tom_roush.fontbox.ttf.TTFParser;
import com.tom_roush.fontbox.ttf.TrueTypeFont;
import com.tom_roush.pdfbox.pdmodel.font.PDType3Font;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDTextState;
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDGraphicsState;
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
        final String editId;
        final float preferredWidth, baseScale;
        final int color;
        OriginalFontStyle style;
        boolean legacyStyle;
        TextRun(int o,String t,RectF b,float x,float y,float s,float a,int color){
            ordinal=o;shifts.put(o,a);text=t;bounds=b;baselineX=x;baselineY=y;
            fontSize=s;adjustment=a;this.color=color;editId=null;
            preferredWidth=0;baseScale=0;
        }
        TextRun(String id,String t,RectF b,float x,float y,float s,float width,float scale,int color){
            ordinal=-1;text=t;bounds=b;baselineX=x;baselineY=y;fontSize=s;adjustment=0;
            editId=id;preferredWidth=width;baseScale=scale;this.color=color;
            legacyStyle=true;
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
                        TextBlocks blocks=readTextBlocks(p);
                        runs=new ArrayList<>();
                        try{
                            RunStripper stripper=new RunStripper(c.getWidth(),c.getHeight());
                            stripper.setStartPage(i+1);stripper.setEndPage(i+1);
                            stripper.getText(doc);
                            // Managed blocks remain whole, including CJK outlines.
                            List<TextRun> raw=new ArrayList<>();
                            for(TextRun run:stripper.runs)
                                if(!blocks.ordinals.contains(run.ordinal))raw.add(run);
                            runs.addAll(groupLines(raw,c.getWidth(),c.getHeight()));
                        }catch(Exception e){warning="原文颜色或绘制状态识别失败，已停用本页原文替换以防止色差";}
                        runs.addAll(blocks.runs);
                        if(runs.isEmpty()&&warning==null)warning="没有可安全编辑的普通文本；扫描件、复杂字形及嵌套对象暂不支持";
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
                    &&r.color==first.color
                    &&first.style!=null&&first.style.same(r.style)
                    &&Math.abs(r.fontSize-first.fontSize)<=Math.max(.01f,first.fontSize*.001f)){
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
                    current.baselineX,current.baselineY,current.fontSize,current.adjustment,current.color);
                merged.style=current.style;merged.style.merge(r.style);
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
        COSBase textData=source.getCOSObject().getDictionaryObject(PF_TEXT_BLOCKS);
        if(textData instanceof COSDictionary)
            copy.getCOSObject().setItem(PF_TEXT_BLOCKS,new COSDictionary((COSDictionary)textData));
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
    // Editable replacement blocks are ordinary PDF page content, not stamps.
    // A private page dictionary stores text and geometry; BMC/EMC delimit the
    // matching drawing operators. No dependence on OCR or glyph extraction.
    private static final COSName PF_TEXT_BLOCKS=COSName.getPDFName("PaperFlowTextBlocks");
    private static final COSName PF_TEXT_VALUE=COSName.getPDFName("Text");
    private static final COSName PF_TEXT_GEOM=COSName.getPDFName("Geometry");
    private static final COSName PF_TEXT_COLOR=COSName.getPDFName("Color");
    private static final COSName PF_TEXT_STYLE=COSName.getPDFName("OriginalStyle");
    private static final String TEXT_PREFIX="PaperFlowText_";
    private static final class BlockRange {
        final int start,end;
        BlockRange(int start,int end){this.start=start;this.end=end;}
    }
    private static final class TextBlocks {
        final Map<String,BlockRange> ranges=new HashMap<>();
        final Set<Integer> ordinals=new HashSet<>();
        final List<TextRun> runs=new ArrayList<>();
    }
    private static COSDictionary textMetadata(PDPage p){
        COSBase raw=p.getCOSObject().getDictionaryObject(PF_TEXT_BLOCKS);
        return raw instanceof COSDictionary?(COSDictionary)raw:new COSDictionary();
    }
    private static List<Object> pageTokens(PDPage p)throws IOException{
        PDFStreamParser parser=new PDFStreamParser(p);parser.parse();return parser.getTokens();
    }
    private static TextBlocks readTextBlocks(PDPage p)throws IOException{
        if(textMetadata(p).size()==0)return new TextBlocks();
        return scanTextBlocks(p,pageTokens(p));
    }
    private static TextBlocks scanTextBlocks(PDPage p,List<Object> tokens)throws IOException{
        TextBlocks result=new TextBlocks();COSDictionary metadata=textMetadata(p);
        if(metadata.size()==0)return result;
        PDRectangle crop=p.getCropBox();float w=crop.getWidth(),h=crop.getHeight();
        int depth=0,blockDepth=0,start=0,operandStart=0,ordinal=0;
        String active=null;Set<Integer> inside=new HashSet<>();
        for(int k=0;k<tokens.size();k++){
            Object token=tokens.get(k);if(!(token instanceof Operator))continue;
            String op=((Operator)token).getName();
            if("BMC".equals(op)||"BDC".equals(op)){
                depth++;
                if(active==null&&"BMC".equals(op)&&k==operandStart+1&&
                   tokens.get(operandStart) instanceof COSName){
                    COSName tag=(COSName)tokens.get(operandStart);
                    if(tag.getName().startsWith(TEXT_PREFIX)&&
                       metadata.getDictionaryObject(tag) instanceof COSDictionary){
                        active=tag.getName();blockDepth=depth;start=operandStart;inside.clear();
                    }
                }
            }else if("EMC".equals(op)){
                if(active!=null&&depth==blockDepth){
                    if(result.ranges.put(active,new BlockRange(start,k+1))!=null)
                        throw new IOException("文本框标识重复，请重新打开原 PDF");
                    result.ordinals.addAll(inside);
                    COSDictionary d=(COSDictionary)metadata.getDictionaryObject(COSName.getPDFName(active));
                    String value=d.getString(PF_TEXT_VALUE);
                    float[] g=numbers(d.getDictionaryObject(PF_TEXT_GEOM),8);
                    // Geometry uses absolute PDF coordinates, so cropping does
                    // not displace the actual text or its selection rectangle.
                    if(value!=null&&!value.trim().isEmpty()&&value.length()<=1000&&g!=null&&
                       g[2]>0&&g[3]>0&&g[4]>0&&g[5]>0&&g[6]>g[7]){
                        float x=(g[0]-crop.getLowerLeftX())/w;
                        float y=1-(g[1]-crop.getLowerLeftY())/h;
                        RectF b=new RectF(x,1-(g[6]-crop.getLowerLeftY())/h,
                            x+g[5]/w,1-(g[7]-crop.getLowerLeftY())/h);
                        if(b.right>0&&b.left<1&&b.bottom>0&&b.top<1&&
                           x>=0&&x<1&&y>=0&&y<=1){
                            TextRun run=new TextRun(active,value,b,x,y,g[2],g[3],g[4],
                                d.getInt(PF_TEXT_COLOR,0xff26354d));
                            COSBase styleData=d.getDictionaryObject(PF_TEXT_STYLE);
                            run.style=OriginalFontStyle.read(styleData);
                            run.legacyStyle=styleData==null;
                            result.runs.add(run);
                        }
                    }
                    active=null;inside.clear();
                }
                depth=Math.max(0,depth-1);
            }
            if("Tj".equals(op)||"TJ".equals(op)){
                if(active!=null)inside.add(ordinal);
                ordinal++;
            }
            operandStart=k+1;
        }
        return result;
    }
    private void writePageTokens(PDPage p,List<Object> tokens)throws IOException{
        PDStream stream=new PDStream(doc);
        try(OutputStream out=stream.createOutputStream(COSName.FLATE_DECODE)){
            new ContentStreamWriter(out).writeTokens(tokens);
        }
        p.setContents(stream);
    }
    /** Remove only selected top-level text operators, preserving their advance. */
    private static List<Object> removeOriginal(List<Object> tokens,TextRun run)throws IOException{
        List<Object> result=new ArrayList<>(),operands=new ArrayList<>();
        int ordinal=0,found=0;
        for(Object token:tokens){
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
        if(run.shifts.isEmpty()||found!=run.shifts.size())
            throw new IOException("原文已改变，请重新选择");
        return result;
    }
    /** Build a self-contained block using the actual page's font resources.
     * Replacing a managed block in place avoids accumulating graphics-state
     * wrappers and keeps the drawing order stable across repeated edits. */
    // Legacy V1.7 blocks already lost their source font. Retain their existing
    // drawing scheme only; never use this path for a newly selected original.
    private List<Object> drawLegacyTextBlock(PDPage p,String id,String[] lines,float size,
            float x,float y,TextBlockLayout.Plan plan,int color)throws IOException{
        PDResources resources=p.getResources();
        if(resources==null){resources=new PDResources();p.setResources(resources);}
        PDPage scratch=new PDPage();scratch.setResources(resources);
        try(PDPageContentStream cs=new PDPageContentStream(doc,scratch,
                PDPageContentStream.AppendMode.OVERWRITE,true,false)){
            cs.saveGraphicsState();ink(cs,color,false);
            cs.transform(new Matrix(plan.scale,0,0,1,x,y));
            for(int k=0;k<lines.length;k++)
                if(!lines[k].trim().isEmpty())drawLine(cs,lines[k],0,-k*plan.advance,size);
            cs.restoreGraphicsState();
        }
        List<Object> result=new ArrayList<>();
        result.add(COSName.getPDFName(id));result.add(Operator.getOperator("BMC"));
        result.addAll(pageTokens(scratch));result.add(Operator.getOperator("EMC"));
        return result;
    }
    int replace(int i,TextRun run,String replacement,int color)throws IOException{
        replacement=TextBlockLayout.normalize(replacement);
        if(replacement.equals(run.text))return i;
        try{
            return updateTextBlock(i,run,replacement,run.baselineX,run.baselineY,
                color,false,run.style);
        }catch(IOException originalFailure){
            OriginalFontStyle reusable=findReusableFullFont(page(i),run,replacement);
            if(reusable==null)throw originalFailure;
            return updateTextBlock(i,run,replacement,run.baselineX,run.baselineY,
                color,false,reusable);
        }
    }
    /** Once a full matching font has been imported on this page, reuse it for
     * other text blocks with the same original subset font automatically. */
    private OriginalFontStyle findReusableFullFont(PDPage page,TextRun run,String replacement){
        if(run.style==null||page.getResources()==null)return null;
        PDResources resources=page.getResources();
        String expected=OriginalFontStyle.normalizedPostScriptName(run.style.fontName);
        for(COSName key:resources.getFontNames()){
            if(key.getName().equals(run.style.fontKey))continue;
            try{
                PDFont candidate=resources.getFont(key);
                if(!(candidate instanceof PDType0Font)||!candidate.isEmbedded()||
                    !expected.equals(OriginalFontStyle.normalizedPostScriptName(candidate.getName())))
                    continue;
                OriginalFontStyle style=run.style.withFullFont(resources,key.getName(),candidate);
                style.encode(resources,TextBlockLayout.normalize(replacement).split("\\n",-1),run.fontSize);
                return style;
            }catch(IOException|RuntimeException ignored){}
        }
        return null;
    }
    /** Replace a subset-font text block with the exact matching full TTF.
     * The complete font is embedded (not subsetted) so later edits, including
     * after exporting and reopening the PDF, can add further characters. */
    int replaceWithFullFont(int i,TextRun run,String replacement,byte[] ttf)throws IOException{
        return replaceWithDownloadedFont(i,run,replacement,ttf,false);
    }
    int replaceWithDownloadedFont(int i,TextRun run,String replacement,byte[] ttf,boolean similar)throws IOException{
        replacement=TextBlockLayout.normalize(replacement);
        if(run.style==null||run.legacyStyle)
            throw new IOException("这段文字没有可继承的原字体信息，无法导入匹配字体");
        if(ttf==null||ttf.length<1024||ttf.length>64*1024*1024)
            throw new IOException("字体文件无效或超过 64 MB");
        PDPage p=page(i);
        PDResources resources=p.getResources();
        if(resources==null){resources=new PDResources();p.setResources(resources);}
        PDType0Font full;
        final TrueTypeFont parsed;
        try{
            parsed=new TTFParser().parse(new ByteArrayInputStream(ttf));
            full=PDType0Font.load(doc,parsed,false);
            // Keep the full font program available for encoding, width checks
            // and later edits until this PDDocument is closed.
            doc.registerTrueTypeFontForClosing(parsed);
        }catch(IOException|RuntimeException e){
            throw new IOException("无法读取此 TTF。请使用完整的 TrueType .ttf 字体文件；当前不支持 CFF 字体或损坏字体。",e);
        }
        if(similar){
            String candidate=OriginalFontStyle.normalizedPostScriptName(full.getName());
            if(!candidate.equals("NotoSansSC-Regular")&&!candidate.equals("NotoSansSC-Bold"))
                throw new IOException("下载字体的内部名称与推荐字体不一致："+candidate);
        }
        if(!similar&&!OriginalFontStyle.normalizedPostScriptName(run.style.fontName).equals(
            OriginalFontStyle.normalizedPostScriptName(full.getName())))
            throw new IOException("字体不匹配：请选择同一版本、同一字重的完整字体");
        full=FullFontUnicode.repair(doc,full,similar?replacement:run.text+"\n"+replacement);
        COSName resourceName=resources.add(full);
        // Verify exact PostScript family and existing glyph widths. If validation
        // fails, the surrounding editor.change() restores the pre-import snapshot.
        OriginalFontStyle replacementStyle=similar?
            run.style.withSimilarFont(resourceName.getName(),full):
            run.style.withFullFont(resources,resourceName.getName(),full);
        return updateTextBlock(i,run,replacement,run.baselineX,run.baselineY,
            run.color,false,replacementStyle);
    }
    int moveText(int i,TextRun run,float dx,float dy)throws IOException{
        dx=TextBlockLayout.move(run.bounds.left,run.bounds.right,dx);
        dy=TextBlockLayout.move(run.bounds.top,run.bounds.bottom,dy);
        if(Math.abs(dx)<.00001f&&Math.abs(dy)<.00001f)return i;
        return updateTextBlock(i,run,run.text,run.baselineX+dx,run.baselineY+dy,
            run.color,true,run.style);
    }
    private int updateTextBlock(int i,TextRun run,String value,float u,float baselineV,
                                int color,boolean moving,OriginalFontStyle style)throws IOException{
        PDPage p=page(i);Visual v=new Visual(p);PDRectangle crop=p.getCropBox();
        if(PageMath.rotation(p.getRotation())!=0)throw new IOException("请先将页面旋转至正常方向");
        if(value.length()>1000)throw new IOException("每次最多 1000 个字符");
        boolean deleting=value.isEmpty();
        float size=run.fontSize,x=v.x(u),baseline=baselineV*v.h;
        float preferred=run.preferredWidth,base=run.baseScale;
        String[] lines=value.split("\n",-1);
        TextBlockLayout.Plan plan=null;
        OriginalFontStyle.Encoded encoded=null;
        // Always retain the selected original's color. The legacy path retains
        // its last saved color too; drawing-tool colors cannot leak into edits.
        color=run.color;
        if(!deleting){
            if(style!=null){
                encoded=style.encode(p.getResources(),lines,size);
                preferred=run.editId==null?Math.max(.01f,(run.bounds.right-run.baselineX)*v.w):run.preferredWidth;
                base=1;
                try{
                    plan=TextBlockLayout.planExact(encoded.widths,size,x,baseline,v.w,v.h);
                }catch(IllegalArgumentException e){throw new IOException(e.getMessage(),e);}
            }else if(run.legacyStyle&&run.editId!=null){
                float[] widths=new float[lines.length];float max=0;
                for(int k=0;k<lines.length;k++){
                    widths[k]=lines[k].trim().isEmpty()?0:lineWidth(lines[k],size);
                    max=Math.max(max,widths[k]);
                }
                float fitBase=base,fitWidth=preferred;
                if(moving&&max>0){fitWidth=run.bounds.width()*v.w;fitBase=fitWidth/max;}
                try{
                    plan=TextBlockLayout.plan(widths,size,fitBase,fitWidth,x,baseline,v.w,v.h);
                }catch(IllegalArgumentException e){throw new IOException(e.getMessage(),e);}
            }else throw new IOException("无法完整保留这段原文的字体或绘制样式，未修改 PDF。请使用字体完整的原始文件。");
        }
        List<Object> tokens=pageTokens(p);
        TextBlocks blocks=scanTextBlocks(p,tokens);
        COSDictionary metadata=new COSDictionary(textMetadata(p));
        String id=run.editId!=null?run.editId:TEXT_PREFIX+UUID.randomUUID().toString().replace("-","");
        COSName key=COSName.getPDFName(id);
        BlockRange range=run.editId==null?null:blocks.ranges.get(id);
        if(run.editId!=null&&range==null)throw new IOException("文本框已改变，请重新选择");
        if(run.editId==null)for(int ordinal:run.shifts.keySet())
            if(blocks.ordinals.contains(ordinal))throw new IOException("原文已改变，请重新选择");
        List<Object> drawn=Collections.emptyList();
        if(!deleting){
            float absX=crop.getLowerLeftX()+x,absY=crop.getLowerLeftY()+v.h-baseline;
            drawn=style!=null?style.draw(p.getResources(),id,encoded,size,absX,absY,plan):
                drawLegacyTextBlock(p,id,lines,size,absX,absY,plan,color);
            COSDictionary d=new COSDictionary();d.setString(PF_TEXT_VALUE,value);
            d.setInt(PF_TEXT_COLOR,color);
            if(style!=null)d.setItem(PF_TEXT_STYLE,style.save());
            COSArray g=new COSArray();
            for(float n:new float[]{absX,absY,size,preferred,base,plan.width,
                    crop.getLowerLeftY()+v.h-plan.top,crop.getLowerLeftY()+v.h-plan.bottom})
                g.add(new COSFloat(n));
            d.setItem(PF_TEXT_GEOM,g);metadata.setItem(key,d);
        }else metadata.removeItem(key);
        List<Object> result=new ArrayList<>();
        if(range!=null){
            result.addAll(tokens.subList(0,range.start));result.addAll(drawn);
            result.addAll(tokens.subList(range.end,tokens.size()));
        }else{
            List<Object> original=removeOriginal(tokens,run);
            if(deleting)result.addAll(original);
            else{
                // Isolate pre-existing page graphics state before appending.
                result.add(Operator.getOperator("q"));result.addAll(original);
                result.add(Operator.getOperator("Q"));result.addAll(drawn);
            }
        }
        writePageTokens(p,result);
        if(metadata.size()==0)p.getCOSObject().removeItem(PF_TEXT_BLOCKS);
        else p.getCOSObject().setItem(PF_TEXT_BLOCKS,metadata);
        return i;
    }
    private static final class RunStripper extends PDFTextStripper{
        final float w,h;
        final List<TextRun> runs=new ArrayList<>();
        int depth=0,ordinal=0;
        List<TextPosition> capture;
        RunStripper(float w,float h)throws IOException{
            this.w=w;this.h=h;
            TextPaintOperators.install(this);
        }
        @Override protected void operatorException(Operator op,List<COSBase> operands,IOException error)throws IOException{
            if(TextPaintOperators.critical(op.getName()))
                throw new IOException("原文颜色或绘制状态解析失败："+op.getName(),error);
            super.operatorException(op,operands,error);
        }
        @Override protected void unsupportedOperator(Operator op,List<COSBase> operands)throws IOException{
            if(TextPaintOperators.critical(op.getName()))
                throw new IOException("缺少原文绘制指令解析器："+op.getName());
            super.unsupportedOperator(op,operands);
        }
        @Override protected void processTextPosition(TextPosition pos){
            if(capture!=null)capture.add(pos);
            super.processTextPosition(pos);
        }
        @Override protected void processOperator(Operator op,List<COSBase> operands)throws IOException{
            boolean top=depth==0;
            if(top)TextPaintOperators.validate(this,op,operands);
            boolean target=top&&("Tj".equals(op.getName())||"TJ".equals(op.getName()));
            int index=target?ordinal++:-1;
            Matrix m=target?getTextMatrix():null;
            float x=0,y=0,a=0,b=0,denom=0;
            boolean eligible=false;int color=0;
            PDGraphicsState paintState=null;
            if(m!=null){
                PDTextState state=getGraphicsState().getTextState();
                PDFont f=state.getFont();
                denom=state.getFontSize()*state.getHorizontalScaling()/100f;
                x=m.getTranslateX();y=m.getTranslateY();a=m.getScaleX();b=m.getShearY();
                eligible=f!=null&&!(f instanceof PDType3Font)&&!f.isVertical()&&Math.abs(denom)>0.0001f
                    &&a*a+b*b>0.00001f&&!state.getRenderingMode().isClip()
                    &&(state.getRenderingMode().isFill()||state.getRenderingMode().isStroke());
                if(eligible)try{
                    // Snapshot before Tj/TJ, not after a later paint instruction.
                    // RGB is only a UI preview; actual components are saved below.
                    PDGraphicsState snapshot=getGraphicsState().clone();
                    color=0xff000000|(state.getRenderingMode().isFill()?
                        snapshot.getNonStrokingColor().toRGB():
                        snapshot.getStrokingColor().toRGB());
                    paintState=snapshot;
                }catch(IOException|RuntimeException ignored){
                    // No fallback black/gray. A run without a reliable paint
                    // snapshot cannot be replaced in fidelity mode.
                    paintState=null;
                }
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
                        addRun(index,positions,shift,color,operands,paintState);
                    }
                }
            }
        }
        void addRun(int index,List<TextPosition> ps,float shift,int color,List<COSBase> operands,
                    PDGraphicsState paintState){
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
            TextRun run=new TextRun(index,text.toString(),bounds,first.getX()/w,
                first.getY()/h,size,shift,color);
            if(paintState!=null)try{
                run.style=OriginalFontStyle.capture(getResources(),paintState,tm,size,operands,ps);
            }catch(IOException|RuntimeException ignored){}
            runs.add(run);
        }
    }
    @Override public void close()throws IOException{
        clear(undo);clear(redo);if(doc!=null){doc.close();doc=null;}
    }
}
