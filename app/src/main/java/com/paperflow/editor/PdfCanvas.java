package com.paperflow.editor;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;

/** The page bitmap is never a scroll container. Page navigation is explicit,
 *  and a horizontal swipe turns pages only at fit zoom in browse mode. */
final class PdfCanvas extends View {
    enum Tool { BROWSE, TEXT, IMAGE, RECT, LINE, INK, ORIGINAL, CROP }
    interface Listener {
        void turn(int delta);
        void tap(float u,float v);
        void gesture(Tool tool,List<float[]> points);
    }
    private final Listener listener;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector scaler;
    private final ArrayList<float[]> points=new ArrayList<>();
    private Bitmap bitmap;
    private List<PdfEditor.TextRun> runs=Collections.emptyList();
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
                multi=true;points.clear();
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
    List<PdfEditor.TextRun> runs(){return runs;}
    void setPage(Bitmap next,List<PdfEditor.TextRun> text){setPage(next,text,true);}
    void setPage(Bitmap next,List<PdfEditor.TextRun> text,boolean resetView){
        if(bitmap!=null&&bitmap!=next)bitmap.recycle();
        bitmap=next;runs=text==null?Collections.emptyList():text;
        if(resetView){zoom=1;offsetX=offsetY=0;}
        if(next!=null)constrain();
        points.clear();started=false;multi=true;
        if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
        invalidate();
    }
    void setTool(Tool t){tool=t;points.clear();invalidate();}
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
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){constrain();}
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
        if(tool==Tool.ORIGINAL){
            for(PdfEditor.TextRun run:runs){
                RectF b=new RectF(px(r,run.bounds.left),py(r,run.bounds.top),
                    px(r,run.bounds.right),py(r,run.bounds.bottom));
                paint.setStyle(Paint.Style.FILL);paint.setColor(0x262863e8);c.drawRect(b,paint);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(0x992863e8);
                c.drawRect(b,paint);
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
    }
    @Override public boolean onTouchEvent(android.view.MotionEvent e){
        if(bitmap==null||!isEnabled()){
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
            return false;
        }
        scaler.onTouchEvent(e);
        float x=e.getX(),y=e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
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
                getParent().requestDisallowInterceptTouchEvent(false);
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
                        else if(tap)performClick();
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
                getParent().requestDisallowInterceptTouchEvent(false);return true;
            default:return true;
        }
    }
    private boolean isDragTool(){
        return tool==Tool.IMAGE||tool==Tool.RECT||tool==Tool.LINE||tool==Tool.INK||tool==Tool.CROP;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}
