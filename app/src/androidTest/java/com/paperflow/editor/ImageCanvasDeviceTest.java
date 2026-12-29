package com.paperflow.editor;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ImageCanvasDeviceTest {
    private static final class Events implements PdfCanvas.Listener{
        int turns,changes,taps,textMoves;String selection;
        PdfEditor.TextRun movedText;float dx,dy;
        RectF area;float angle;
        public void turn(int delta){turns++;}
        public void tap(float u,float v){taps++;}
        public void textMoved(PdfEditor.TextRun run,float dx,float dy){
            textMoves++;movedText=run;this.dx=dx;this.dy=dy;
        }
        public void gesture(PdfCanvas.Tool tool,List<float[]> points){}
        public void imageSelected(String id){selection=id;}
        public void imageChanged(String id,RectF a,float angle){
            changes++;selection=id;area=new RectF(a);this.angle=angle;
        }
    }
    private void event(PdfCanvas canvas,long start,int action,float x,float y){
        MotionEvent e=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,x,y,0);
        try{assertTrue(canvas.onTouchEvent(e));}finally{e.recycle();}
    }
    private void drag(PdfCanvas canvas,float x,float y,float toX,float toY,int end){
        long start=SystemClock.uptimeMillis();
        event(canvas,start,MotionEvent.ACTION_DOWN,x,y);
        event(canvas,start,MotionEvent.ACTION_MOVE,toX,toY);
        event(canvas,start,end,toX,toY);
    }
    @Test public void selectMoveResizeRotateAndCancel(){
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
            float density=ctx.getResources().getDisplayMetrics().density;
            Events events=new Events();PdfCanvas canvas=new PdfCanvas(ctx,events);
            int w=Math.round(360*density),h=Math.round(520*density);
            canvas.layout(0,0,w,h);
            float fit=Math.min((w-24*density)/300,(h-24*density)/400);
            float pw=300*fit,ph=400*fit,left=(w-pw)/2,top=(h-ph)/2;
            RectF area=new RectF(.25f,.35f,.65f,.55f);
            PdfEditor.ImageItem item=new PdfEditor.ImageItem("test",area,0);
            List<PdfEditor.ImageItem> items=Collections.singletonList(item);
            float cx=left+area.centerX()*pw,cy=top+area.centerY()*ph;
            try{
                canvas.setPage(new PdfEditor.Rendered(Bitmap.createBitmap(300,400,Bitmap.Config.ARGB_8888),
                    Collections.emptyList(),null,items,null,null),true);
                drag(canvas,cx,cy,cx,cy,MotionEvent.ACTION_UP);
                assertEquals("test",events.selection);assertEquals(0,events.changes);
                canvas.setPage(new PdfEditor.Rendered(Bitmap.createBitmap(300,400,Bitmap.Config.ARGB_8888),
                    Collections.emptyList(),null,items,item,Bitmap.createBitmap(120,60,Bitmap.Config.ARGB_8888)),true);
                canvas.setTool(PdfCanvas.Tool.IMAGE_EDIT);
                drag(canvas,cx,cy,cx+20*density,cy+12*density,MotionEvent.ACTION_UP);
                assertEquals(1,events.changes);
                assertEquals(area.centerX()+20*density/pw,events.area.centerX(),.002f);
                assertEquals(area.centerY()+12*density/ph,events.area.centerY(),.002f);
                // Keep the original selection in this isolated canvas test.
                float brX=left+area.right*pw,brY=top+area.bottom*ph;
                drag(canvas,brX,brY,brX+area.width()*pw*.25f,brY+area.height()*ph*.25f,MotionEvent.ACTION_UP);
                assertEquals(2,events.changes);
                assertEquals(area.left,events.area.left,.002f);assertEquals(area.top,events.area.top,.002f);
                assertEquals(area.width()*1.25f,events.area.width(),.002f);
                float knobY=top+area.top*ph-30*density;
                drag(canvas,cx,knobY,cx+(cy-knobY),cy,MotionEvent.ACTION_UP);
                assertEquals(3,events.changes);assertEquals(90f,events.angle,.2f);
                drag(canvas,cx,cy,cx-25*density,cy,MotionEvent.ACTION_CANCEL);
                assertEquals(3,events.changes);assertEquals(0,events.turns);
            }finally{canvas.setPage(null,null);}
        });
    }

    @Test public void originalTextTapDragAndCancel(){
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
            float density=ctx.getResources().getDisplayMetrics().density;
            Events events=new Events();PdfCanvas canvas=new PdfCanvas(ctx,events);
            int w=Math.round(360*density),h=Math.round(520*density);
            canvas.layout(0,0,w,h);
            float fit=Math.min((w-24*density)/300,(h-24*density)/400);
            float pw=300*fit,ph=400*fit,left=(w-pw)/2,top=(h-ph)/2;
            RectF area=new RectF(.2f,.3f,.7f,.4f);
            PdfEditor.TextRun run=new PdfEditor.TextRun("text","第一行\n第二行",area,.2f,.34f,
                12,150,1,0xff000000);
            float cx=left+area.centerX()*pw,cy=top+area.centerY()*ph;
            try{
                canvas.setPage(Bitmap.createBitmap(300,400,Bitmap.Config.ARGB_8888),
                    Collections.singletonList(run),true);
                canvas.setTool(PdfCanvas.Tool.ORIGINAL);
                drag(canvas,cx,cy,cx,cy,MotionEvent.ACTION_UP);
                assertEquals(1,events.taps);assertEquals(0,events.textMoves);
                drag(canvas,cx,cy,cx+20*density,cy+30*density,MotionEvent.ACTION_UP);
                assertEquals(1,events.textMoves);assertEquals(1,events.taps);
                assertSame(run,events.movedText);
                assertEquals(20*density/pw,events.dx,.002f);
                assertEquals(30*density/ph,events.dy,.002f);
                drag(canvas,cx,cy,cx-1000*density,cy+1000*density,MotionEvent.ACTION_UP);
                assertEquals(2,events.textMoves);
                assertEquals(-area.left,events.dx,.002f);
                assertEquals(1-area.bottom,events.dy,.002f);
                drag(canvas,cx,cy,cx+30*density,cy,MotionEvent.ACTION_CANCEL);
                assertEquals(2,events.textMoves);assertEquals(0,events.turns);
            }finally{canvas.setPage(null,null);}
        });
    }
}
