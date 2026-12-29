package com.paperflow.editor;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;

/** The page bitmap is never a scroll container. Page navigation is explicit,
 *  and a horizontal swipe turns pages only at fit zoom in browse mode. */
final class PdfCanvas extends View {
    enum Tool { BROWSE, TEXT, IMAGE, RECT, LINE, INK, ORIGINAL, CROP, IMAGE_EDIT }
    interface Listener {
        void turn(int delta);
        void tap(float u,float v);
        void gesture(Tool tool,List<float[]> points);
        void imageSelected(String id);
        void imageChanged(String id,RectF area,float angle);
        void textMoved(PdfEditor.TextRun run,float dx,float dy);
    }
    private final Listener listener;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector scaler;
    private final ArrayList<float[]> points=new ArrayList<>();
    private Bitmap bitmap,imageBitmap;
    private List<PdfEditor.ImageItem> images=Collections.emptyList();
    private PdfEditor.ImageItem selectedImage;
    private ImageTransform gestureStart,preview;
    private RectF gesturePage;
    private enum ImageDrag { MOVE, SCALE, ROTATE }
    private ImageDrag imageDrag;
    private int cornerX,cornerY;
    private static final int BLUE=0xff2863e8;
    private static final int[][] CORNERS={{-1,-1},{1,-1},{1,1},{-1,1}};
    private List<PdfEditor.TextRun> runs=Collections.emptyList();
    private PdfEditor.TextRun draggedText;
    private boolean textDragging;
    private float textDx,textDy;
    private Tool tool=Tool.BROWSE;
    private float zoom=1,offsetX=0,offsetY=0;
    private float downX,downY,lastX,lastY,lastFocusX,lastFocusY;
    private boolean multi,started;
    private int ink=0xff2863e8;
    private float stroke=2;
    private final float density;

    PdfCanvas(Context context,Listener listener){
        super(context);this.listener=listener;
        density=getResources().getDisplayMetrics().density;
        setContentDescription("PDF 页面预览");
        setLayerType(View.LAYER_TYPE_SOFTWARE,null);
        scaler=new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(ScaleGestureDetector d){
                multi=true;points.clear();cancelImageGesture();cancelTextGesture();
                lastFocusX=d.getFocusX();lastFocusY=d.getFocusY();
                invalidate();return bitmap!=null;
            }
            @Override public boolean onScale(ScaleGestureDetector d){
                RectF before=pageRect();
                if(bitmap==null||before.width()<=0||before.height()<=0)return false;
                float u=(lastFocusX-before.left)/before.width();
                float v=(lastFocusY-before.top)/before.height();
                zoom=Math.max(1f,Math.min(5f,zoom*d.getScaleFactor()));
                RectF after=pageRect();
                offsetX+=d.getFocusX()-(after.left+u*after.width());
                offsetY+=d.getFocusY()-(after.top+v*after.height());
                lastFocusX=d.getFocusX();lastFocusY=d.getFocusY();
                constrain();invalidate();return true;
            }
        });
        scaler.setQuickScaleEnabled(false);
    }
    boolean hasPage(){return bitmap!=null;}
    boolean hasEditableImages(){return !images.isEmpty();}
    List<PdfEditor.TextRun> runs(){return runs;}
    void updateSelectedImage(String id,RectF area,float angle){
        if(selectedImage==null||!selectedImage.id.equals(id))return;
        selectedImage=new PdfEditor.ImageItem(id,new RectF(area),angle);
        List<PdfEditor.ImageItem> updated=new ArrayList<>(images);
        for(int k=0;k<updated.size();k++)if(id.equals(updated.get(k).id)){
            updated.set(k,selectedImage);break;
        }
        images=updated;cancelImageGesture();invalidate();
    }
    void setPage(Bitmap next,List<PdfEditor.TextRun> text){setPage(next,text,true);}
    void setPage(Bitmap next,List<PdfEditor.TextRun> text,boolean resetView){
        setPage(next,text,Collections.emptyList(),null,null,resetView);
    }
    void setPage(PdfEditor.Rendered rendered,boolean resetView){
        setPage(rendered.bitmap,rendered.runs,rendered.images,rendered.selectedImage,
            rendered.imageBitmap,resetView);
    }
    private void setPage(Bitmap next,List<PdfEditor.TextRun> text,List<PdfEditor.ImageItem> items,
                         PdfEditor.ImageItem selected,Bitmap layer,boolean resetView){
        if(bitmap!=null&&bitmap!=next)bitmap.recycle();
        if(imageBitmap!=null&&imageBitmap!=layer)imageBitmap.recycle();
        bitmap=next;runs=text==null?Collections.emptyList():text;
        images=items;selectedImage=selected;imageBitmap=layer;
        cancelImageGesture();cancelTextGesture();
        if(resetView){zoom=1;offsetX=offsetY=0;}
        if(next!=null)constrain();
        points.clear();started=false;multi=true;
        disallowIntercept(false);invalidate();
    }
    void setTool(Tool t){
        if(tool!=t){cancelImageGesture();cancelTextGesture();points.clear();started=false;multi=true;}
        tool=t;invalidate();
    }
    private void disallowIntercept(boolean disallow){
        if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(disallow);
    }
    private void cancelImageGesture(){imageDrag=null;gestureStart=null;gesturePage=null;preview=null;}
    private void cancelTextGesture(){draggedText=null;textDragging=false;textDx=textDy=0;}
    void setInk(int c,float w){ink=c;stroke=w;invalidate();}
    private float dp(float n){return n*density;}
    private RectF pageRect(){
        if(bitmap==null)return new RectF();
        float w=Math.max(1,getWidth()-dp(24)),h=Math.max(1,getHeight()-dp(24));
        float fit=Math.min(w/bitmap.getWidth(),h/bitmap.getHeight())*zoom;
        float bw=bitmap.getWidth()*fit,bh=bitmap.getHeight()*fit;
        float x=(getWidth()-bw)/2+offsetX,y=(getHeight()-bh)/2+offsetY;
        return new RectF(x,y,x+bw,y+bh);
    }
    private void constrain(){
        RectF r=pageRect();
        float maxX=Math.max(0,(r.width()-getWidth()+dp(24))/2);
        float maxY=Math.max(0,(r.height()-getHeight()+dp(24))/2);
        offsetX=Math.max(-maxX,Math.min(maxX,offsetX));
        offsetY=Math.max(-maxY,Math.min(maxY,offsetY));
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        if(imageDrag!=null||draggedText!=null){cancelImageGesture();cancelTextGesture();multi=true;}
        constrain();
    }
    private float[] point(float x,float y){
        RectF r=pageRect();
        return new float[]{PageMath.clamp((x-r.left)/r.width()),PageMath.clamp((y-r.top)/r.height())};
    }
    private float px(RectF r,float u){return r.left+u*r.width();}
    private float py(RectF r,float v){return r.top+v*r.height();}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);if(bitmap==null)return;
        RectF r=pageRect();
        paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);
        paint.setShadowLayer(dp(7),0,dp(3),0x300d2344);
        c.drawRect(r,paint);paint.clearShadowLayer();
        c.drawBitmap(bitmap,null,r,paint);
        c.save();c.clipRect(r);
        if(tool==Tool.IMAGE_EDIT&&selectedImage!=null&&imageBitmap!=null){
            ImageTransform g=preview!=null?preview:geometry(r,selectedImage);
            c.save();c.translate(r.left+g.cx,r.top+g.cy);c.rotate(g.angle);
            paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);
            c.drawBitmap(imageBitmap,null,new RectF(-g.w/2,-g.h/2,g.w/2,g.h/2),paint);
            c.restore();
        }
        if(tool==Tool.ORIGINAL){
            for(PdfEditor.TextRun run:runs){
                if(textDragging&&run==draggedText)continue;
                RectF b=textRect(r,run);
                paint.setStyle(Paint.Style.FILL);paint.setColor(0x262863e8);c.drawRect(b,paint);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(0x992863e8);
                c.drawRect(b,paint);
            }
            if(textDragging&&draggedText!=null){
                // A translucent pixel preview follows the finger. The original
                // remains in the page bitmap until the PDF worker commits the move.
                RectF target=textRect(r,draggedText);
                float dx=textDx*r.width(),dy=textDy*r.height();
                target.offset(dx,dy);
                c.save();c.clipRect(target);c.translate(dx,dy);
                paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);paint.setAlpha(205);
                c.drawBitmap(bitmap,null,r,paint);paint.setAlpha(255);c.restore();
                paint.setStyle(Paint.Style.FILL);paint.setColor(0x182863e8);c.drawRect(target,paint);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(3));paint.setColor(Color.WHITE);
                c.drawRect(target,paint);paint.setStrokeWidth(dp(1.6f));paint.setColor(BLUE);
                c.drawRect(target,paint);
            }
        }
        if(points.size()>=2){
            float[] a=points.get(0),b=points.get(points.size()-1);
            RectF box=new RectF(Math.min(px(r,a[0]),px(r,b[0])),Math.min(py(r,a[1]),py(r,b[1])),
                Math.max(px(r,a[0]),px(r,b[0])),Math.max(py(r,a[1]),py(r,b[1])));
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(Math.max(1.5f,stroke)));
            paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);paint.setColor(ink);
            if(tool==Tool.CROP||tool==Tool.IMAGE){
                paint.setStyle(Paint.Style.FILL);paint.setColor(0x302863e8);c.drawRect(box,paint);
                paint.setStyle(Paint.Style.STROKE);paint.setColor(0xff2863e8);paint.setStrokeWidth(dp(2));
                paint.setPathEffect(new DashPathEffect(new float[]{dp(6),dp(4)},0));c.drawRect(box,paint);
                paint.setPathEffect(null);
            }else if(tool==Tool.RECT)c.drawRect(box,paint);
            else if(tool==Tool.LINE)c.drawLine(px(r,a[0]),py(r,a[1]),px(r,b[0]),py(r,b[1]),paint);
            else if(tool==Tool.INK){
                Path path=new Path();path.moveTo(px(r,a[0]),py(r,a[1]));
                for(float[] p:points)path.lineTo(px(r,p[0]),py(r,p[1]));
                c.drawPath(path,paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);c.restore();
        if(tool==Tool.IMAGE_EDIT){
            if(selectedImage!=null&&imageBitmap!=null)
                drawImageFrame(c,r,preview!=null?preview:geometry(r,selectedImage));
            else{
                // The thin outlines identify the actual selectable images, not a list.
                c.save();c.clipRect(r);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.2f));
                paint.setColor(0xaa2863e8);
                paint.setPathEffect(new DashPathEffect(new float[]{dp(5),dp(3)},0));
                for(PdfEditor.ImageItem item:images)c.drawPath(frame(r,geometry(r,item)),paint);
                paint.setPathEffect(null);paint.setStyle(Paint.Style.FILL);c.restore();
            }
        }
    }
    private ImageTransform geometry(RectF r,PdfEditor.ImageItem item){
        return new ImageTransform(item.area.centerX()*r.width(),item.area.centerY()*r.height(),
            item.area.width()*r.width(),item.area.height()*r.height(),item.angle);
    }
    private Path frame(RectF r,ImageTransform g){
        Path p=new Path();
        for(int k=0;k<CORNERS.length;k++){
            float[] q=g.corner(CORNERS[k][0],CORNERS[k][1]);
            if(k==0)p.moveTo(r.left+q[0],r.top+q[1]);else p.lineTo(r.left+q[0],r.top+q[1]);
        }
        p.close();return p;
    }
    /** Rotation knob uses the first visible side, so images near an edge remain editable.
     *  Return the attachment point and knob center in view coordinates. */
    private float[] rotationKnob(RectF r,ImageTransform g){
        float d=dp(30),margin=dp(15);
        float[][] sides={{0,-g.h/2,0,-d},{0,g.h/2,0,d},{g.w/2,0,d,0},{-g.w/2,0,-d,0}};
        float[] best=null;float bestScore=-Float.MAX_VALUE;
        for(float[] s:sides){
            float[] a=g.at(s[0],s[1]),b=g.at(s[0]+s[2],s[1]+s[3]);
            float x=r.left+b[0],y=r.top+b[1];
            float score=Math.min(Math.min(x,getWidth()-x),Math.min(y,getHeight()-y));
            float[] candidate={r.left+a[0],r.top+a[1],x,y};
            if(score>=margin)return candidate;
            if(score>bestScore){bestScore=score;best=candidate;}
        }
        return best;
    }
    private float cornerRadius(ImageTransform g){
        return Math.min(dp(5.5f),Math.max(dp(2.5f),Math.min(g.w,g.h)*.16f));
    }
    private void drawImageFrame(Canvas c,RectF r,ImageTransform g){
        Path path=frame(r,g);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(3.5f));paint.setColor(Color.WHITE);
        c.drawPath(path,paint);paint.setStrokeWidth(dp(1.6f));paint.setColor(BLUE);c.drawPath(path,paint);
        float radius=cornerRadius(g);
        for(int[] corner:CORNERS){
            float[] q=g.corner(corner[0],corner[1]);float x=r.left+q[0],y=r.top+q[1];
            paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);c.drawCircle(x,y,radius,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setColor(BLUE);paint.setStrokeWidth(dp(1.5f));
            c.drawCircle(x,y,radius,paint);
        }
        float[] k=rotationKnob(r,g);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.6f));paint.setColor(BLUE);
        c.drawLine(k[0],k[1],k[2],k[3],paint);
        paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);c.drawCircle(k[2],k[3],dp(11),paint);
        paint.setStyle(Paint.Style.STROKE);paint.setColor(BLUE);c.drawCircle(k[2],k[3],dp(11),paint);
        RectF arc=new RectF(k[2]-dp(5),k[3]-dp(5),k[2]+dp(5),k[3]+dp(5));
        c.drawArc(arc,-90,270,false,paint);
        c.drawLine(k[2]-dp(5),k[3],k[2]-dp(8),k[3]+dp(1),paint);
        c.drawLine(k[2]-dp(5),k[3],k[2]-dp(3),k[3]+dp(3),paint);
        paint.setStyle(Paint.Style.FILL);
    }
    private String hitImage(RectF r,float x,float y){
        if(!r.contains(x,y))return null;
        for(int i=images.size()-1;i>=0;i--){
            PdfEditor.ImageItem item=images.get(i);
            if(geometry(r,item).contains(x-r.left,y-r.top,dp(3)))return item.id;
        }
        return null;
    }
    private void startImageGesture(float x,float y){
        cancelImageGesture();
        if(selectedImage==null||imageBitmap==null)return;
        RectF r=pageRect();ImageTransform g=geometry(r,selectedImage);
        float[] knob=rotationKnob(r,g);
        if(Math.hypot(x-knob[2],y-knob[3])<=dp(18))imageDrag=ImageDrag.ROTATE;
        else{
            float best=Math.min(dp(19),Math.max(dp(6),Math.min(g.w,g.h)*.32f));
            for(int[] corner:CORNERS){
                float[] q=g.corner(corner[0],corner[1]);
                float distance=(float)Math.hypot(x-r.left-q[0],y-r.top-q[1]);
                if(distance<=best){
                    best=distance;imageDrag=ImageDrag.SCALE;cornerX=corner[0];cornerY=corner[1];
                }
            }
            if(imageDrag==null&&r.contains(x,y)&&g.contains(x-r.left,y-r.top,0))
                imageDrag=ImageDrag.MOVE;
        }
        if(imageDrag!=null){gestureStart=g;preview=g;gesturePage=r;}
    }
    private void updateImageGesture(float x,float y){
        if(imageDrag==null||gestureStart==null)return;
        float dx=x-downX,dy=y-downY;
        switch(imageDrag){
            case MOVE:preview=gestureStart.move(dx,dy,gesturePage.width(),gesturePage.height());break;
            case SCALE:preview=gestureStart.scale(cornerX,cornerY,dx,dy,
                Math.min(dp(28),Math.min(gesturePage.width(),gesturePage.height())*.08f),
                2*Math.max(gesturePage.width(),gesturePage.height()),
                gesturePage.width(),gesturePage.height());break;
            case ROTATE:preview=gestureStart.rotate(downX-gesturePage.left,downY-gesturePage.top,
                x-gesturePage.left,y-gesturePage.top);break;
        }
    }
    private boolean imageTouch(MotionEvent e){
        scaler.onTouchEvent(e);
        float x=e.getX(),y=e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                disallowIntercept(true);downX=lastX=x;downY=lastY=y;multi=false;
                startImageGesture(x,y);invalidate();return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                multi=true;cancelImageGesture();invalidate();return true;
            case MotionEvent.ACTION_MOVE:
                if(multi||scaler.isInProgress())return true;
                if(imageDrag!=null)updateImageGesture(x,y);
                else if(zoom>1.001f){
                    offsetX+=x-lastX;offsetY+=y-lastY;constrain();
                }
                lastX=x;lastY=y;invalidate();return true;
            case MotionEvent.ACTION_UP:
                disallowIntercept(false);
                if(!multi){
                    if(imageDrag!=null){
                        updateImageGesture(x,y);
                        ImageTransform g=preview;RectF r=gesturePage;
                        // One committed PDF change per gesture, never one per motion event.
                        boolean changed=g!=null&&g.differs(gestureStart)&&
                            Math.hypot(x-downX,y-downY)>=dp(2);
                        String id=selectedImage.id;
                        cancelImageGesture();
                        if(changed){
                            RectF area=new RectF((g.cx-g.w/2)/r.width(),(g.cy-g.h/2)/r.height(),
                                (g.cx+g.w/2)/r.width(),(g.cy+g.h/2)/r.height());
                            listener.imageChanged(id,area,g.angle);
                        }
                    }else if(Math.hypot(x-downX,y-downY)<dp(12)){
                        String id=hitImage(pageRect(),x,y);
                        if(!Objects.equals(id,selectedImage==null?null:selectedImage.id))
                            listener.imageSelected(id);
                        performClick();
                    }
                }
                cancelImageGesture();invalidate();return true;
            case MotionEvent.ACTION_CANCEL:
                disallowIntercept(false);cancelImageGesture();multi=false;invalidate();return true;
            default:return true;
        }
    }
    private RectF textRect(RectF page,PdfEditor.TextRun run){
        return new RectF(px(page,run.bounds.left),py(page,run.bounds.top),
            px(page,run.bounds.right),py(page,run.bounds.bottom));
    }
    PdfEditor.TextRun textAt(float u,float v){
        PdfEditor.TextRun best=null;float area=Float.MAX_VALUE;
        // Prefer actual hit boxes over expanded touch targets. Managed
        // multiline blocks stay whole and are never split into individual lines.
        for(int pass=0;pass<2;pass++){
            for(PdfEditor.TextRun run:runs){
                RectF b=new RectF(run.bounds);
                if(pass==1)b.inset(-.006f,-.006f);
                float a=run.bounds.width()*run.bounds.height();
                if(b.contains(u,v)&&(best==null||
                    (run.editId!=null&&best.editId==null)||
                    ((run.editId==null)==(best.editId==null)&&a<area))){
                    best=run;area=a;
                }
            }
            if(best!=null)return best;
        }
        return null;
    }
    private void updateTextGesture(float x,float y){
        if(draggedText==null)return;
        RectF r=pageRect();
        if(r.width()<=0||r.height()<=0)return;
        textDx=TextBlockLayout.move(draggedText.bounds.left,draggedText.bounds.right,
            (x-downX)/r.width());
        textDy=TextBlockLayout.move(draggedText.bounds.top,draggedText.bounds.bottom,
            (y-downY)/r.height());
    }
    private boolean textTouch(MotionEvent e){
        scaler.onTouchEvent(e);
        float x=e.getX(),y=e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                disallowIntercept(true);downX=lastX=x;downY=lastY=y;multi=false;
                cancelTextGesture();started=pageRect().contains(x,y);
                if(started){float[] p=point(x,y);draggedText=textAt(p[0],p[1]);}
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                multi=true;cancelTextGesture();invalidate();return true;
            case MotionEvent.ACTION_MOVE:
                if(multi||scaler.isInProgress())return true;
                if(draggedText!=null){
                    if(Math.hypot(x-downX,y-downY)>=dp(8))textDragging=true;
                    if(textDragging)updateTextGesture(x,y);
                }else if(zoom>1.001f){
                    offsetX+=x-lastX;offsetY+=y-lastY;constrain();
                }
                lastX=x;lastY=y;invalidate();return true;
            case MotionEvent.ACTION_UP:
                disallowIntercept(false);
                if(!multi){
                    float distance=(float)Math.hypot(x-downX,y-downY);
                    if(draggedText!=null&&(textDragging||distance>=dp(8))){
                        updateTextGesture(x,y);
                        PdfEditor.TextRun run=draggedText;float dx=textDx,dy=textDy;
                        cancelTextGesture();
                        if(Math.abs(dx)>.00001f||Math.abs(dy)>.00001f)
                            listener.textMoved(run,dx,dy);
                    }else if(started&&distance<dp(8)){
                        float[] p=point(downX,downY);cancelTextGesture();
                        listener.tap(p[0],p[1]);performClick();
                    }
                }
                cancelTextGesture();invalidate();return true;
            case MotionEvent.ACTION_CANCEL:
                disallowIntercept(false);cancelTextGesture();multi=false;invalidate();return true;
            default:return true;
        }
    }
    @Override public boolean onTouchEvent(android.view.MotionEvent e){
        if(bitmap==null||!isEnabled()){
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
            return false;
        }
        if(tool==Tool.IMAGE_EDIT)return imageTouch(e);
        if(tool==Tool.ORIGINAL)return textTouch(e);
        scaler.onTouchEvent(e);
        float x=e.getX(),y=e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                disallowIntercept(true);
                downX=lastX=x;downY=lastY=y;multi=false;
                started=pageRect().contains(x,y);points.clear();
                if(started&&isDragTool())points.add(point(x,y));
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                multi=true;points.clear();invalidate();return true;
            case MotionEvent.ACTION_MOVE:
                if(multi||scaler.isInProgress())return true;
                if(tool==Tool.BROWSE&&zoom>1.001f){
                    offsetX+=x-lastX;offsetY+=y-lastY;constrain();
                }else if(started&&isDragTool()){
                    float[] p=point(x,y);
                    if(tool==Tool.INK){
                        if(points.size()<4000)points.add(p);
                    }else{
                        if(points.size()==1)points.add(p);else points.set(1,p);
                    }
                }
                lastX=x;lastY=y;invalidate();return true;
            case MotionEvent.ACTION_UP:
                disallowIntercept(false);
                if(!multi){
                    float dx=x-downX,dy=y-downY;
                    boolean tap=Math.hypot(dx,dy)<dp(12);
                        if(tool==Tool.INK&&points.size()>2){
                            RectF r=pageRect();float[] origin=points.get(0);
                            for(float[] p:points)if(Math.hypot((p[0]-origin[0])*r.width(),
                                (p[1]-origin[1])*r.height())>=dp(12)){tap=false;break;}
                        }
                    if(tool==Tool.BROWSE){
                        if(zoom<=1.001f&&Math.abs(dx)>dp(55)&&Math.abs(dx)>1.4f*Math.abs(dy))
                            listener.turn(dx<0?1:-1);
                        else if(tap){
                            String id=hitImage(pageRect(),x,y);
                            if(id!=null)listener.imageSelected(id);
                            performClick();
                        }
                    }else if(started){
                        if(isDragTool()&&!tap){
                            if(points.size()==1)points.add(point(x,y));
                            else if(tool==Tool.INK)points.add(point(x,y));
                            else points.set(1,point(x,y));
                            listener.gesture(tool,new ArrayList<>(points));
                        }else if(tap){
                            float[] p=point(x,y);listener.tap(p[0],p[1]);performClick();
                        }
                    }
                }
                points.clear();invalidate();return true;
            case MotionEvent.ACTION_CANCEL:
                points.clear();multi=false;invalidate();
                disallowIntercept(false);return true;
            default:return true;
        }
    }
    private boolean isDragTool(){
        return tool==Tool.IMAGE||tool==Tool.RECT||tool==Tool.LINE||tool==Tool.INK||tool==Tool.CROP;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}
