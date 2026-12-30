package com.paperflow.editor;

import android.content.Context;
import android.graphics.RectF;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.Base64;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.Arrays;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PdfEditorDeviceTest {
    private Context context(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        PDFBoxResourceLoader.init(c);return c;
    }
    private byte[] fixture()throws Exception{
        try(PDDocument doc=new PDDocument();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            for(int i=1;i<=12;i++){
                PDPage page=new PDPage(PDRectangle.A4);doc.addPage(page);
                try(PDPageContentStream cs=new PDPageContentStream(doc,page)){
                    cs.beginText();cs.setFont(PDType1Font.HELVETICA,18);
                    cs.newLineAtOffset(40,740);cs.showText("Page "+i);
                    cs.newLineAtOffset(0,-35);cs.showText("Keep this text");
                    cs.endText();
                }
            }
            doc.save(out);return out.toByteArray();
        }
    }
    @Test public void multiPageRenderingAndPageManagement()throws Exception{
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(fixture()));assertEquals(12,editor.count());
            for(int i=0;i<12;i++){
                PdfEditor.Rendered rendered=editor.render(i,true);
                assertNotNull(rendered.bitmap);
                assertTrue(rendered.runs.stream().anyMatch(r->r.text.startsWith("Page ")));
                rendered.bitmap.recycle();
            }
            assertEquals(11,editor.change(0,()->editor.move(0,11)));
            assertEquals(12,editor.change(11,()->editor.duplicate(11)));
            assertEquals(13,editor.count());
            editor.change(12,()->editor.delete(12));assertEquals(12,editor.count());
            editor.change(0,()->editor.rotate(0,90));
            editor.change(0,()->editor.crop(0,new RectF(.1f,.1f,.9f,.9f)));
            PdfEditor.Rendered cropped=editor.render(0,false);
            assertTrue(cropped.bitmap.getWidth()>cropped.bitmap.getHeight());
            cropped.bitmap.recycle();
            editor.undo(0);editor.redo(0);
            File exported=editor.exportTemp();
            try(PDDocument reopened=PDDocument.load(exported)){
                assertEquals(12,reopened.getNumberOfPages());
                assertEquals(90,reopened.getPage(0).getRotation());
                PDFTextStripper stripper=new PDFTextStripper();
                stripper.setStartPage(12);stripper.setEndPage(12);
                assertTrue(stripper.getText(reopened).contains("Page 1"));
            }finally{exported.delete();}
        }
    }
    @Test public void failedEditRollsBack()throws Exception{
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(fixture()));
            try{
                editor.change(0,()->{editor.delete(0);throw new IOException("test rollback");});
                fail("Expected rollback");
            }catch(IOException expected){assertEquals("test rollback",expected.getMessage());}
            assertEquals(12,editor.count());
            assertFalse(editor.canUndo());
            PdfEditor.Rendered r=editor.render(0,true);
            try{assertTrue(r.runs.stream().anyMatch(x->x.text.equals("Page 1")));}
            finally{r.bitmap.recycle();}
        }
    }
    @Test public void originalTextIsRemovedNotCovered()throws Exception{
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(fixture()));
            PdfEditor.Rendered r=editor.render(0,true);
            PdfEditor.TextRun selected=r.runs.stream().filter(x->x.text.equals("Page 1")).findFirst().orElseThrow(AssertionError::new);
            r.bitmap.recycle();
            editor.change(0,()->editor.replace(0,selected,"Updated",0xff26354d));
            editor.change(0,()->editor.shape(0,"line",Arrays.asList(new float[]{.1f,.4f},new float[]{.8f,.4f}),0xff2863e8,2));
            File exported=editor.exportTemp();
            try(PDDocument reopened=PDDocument.load(exported)){
                PDFTextStripper stripper=new PDFTextStripper();stripper.setStartPage(1);stripper.setEndPage(1);
                String text=stripper.getText(reopened);
                assertFalse(text.contains("Page 1"));
                assertTrue(text.contains("Updated"));
                assertTrue(text.contains("Keep this text"));
            }finally{exported.delete();}
        }
    }

    private static int pixel(Bitmap b,float u,float v){
        return b.getPixel(Math.max(0,Math.min(b.getWidth()-1,(int)(u*b.getWidth()))),
            Math.max(0,Math.min(b.getHeight()-1,(int)(v*b.getHeight()))));
    }
    private static boolean red(int c){return Color.red(c)>200&&Color.green(c)<70&&Color.blue(c)<70;}
    private static boolean blue(int c){return Color.blue(c)>200&&Color.green(c)<70&&Color.red(c)<70;}
    private static boolean white(int c){return Color.red(c)>235&&Color.green(c)>235&&Color.blue(c)>235;}
    @Test public void editableImagePreviewAndExport()throws Exception{
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(fixture()));
            Bitmap picture=Bitmap.createBitmap(120,60,Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(picture);Paint p=new Paint();
            p.setColor(Color.RED);c.drawRect(0,0,60,60,p);
            p.setColor(Color.BLUE);c.drawRect(60,0,120,60,p);
            try{
                editor.change(0,()->editor.image(0,picture,new RectF(.15f,.35f,.45f,.55f),"test-image"));
            }finally{picture.recycle();}
            PdfEditor.ImageItem original=editor.images(0).get(0);
            float u=original.area.centerX()-original.area.width()/4,v=original.area.centerY();
            PdfEditor.Rendered normal=editor.render(0,false);
            try{assertTrue("inserted red pixels",red(pixel(normal.bitmap,u,v)));}
            finally{normal.recycle();}
            PdfEditor.Rendered preview=editor.render(0,false,true,original.id);
            try{
                assertNotNull(preview.selectedImage);assertNotNull(preview.imageBitmap);
                assertTrue("no old image ghost",white(pixel(preview.bitmap,u,v)));
                assertTrue(red(pixel(preview.imageBitmap,.25f,.5f)));
                assertTrue(blue(pixel(preview.imageBitmap,.75f,.5f)));
            }finally{preview.recycle();}
            // Rendering the preview must not remove the stamp from the document.
            assertEquals(1,editor.images(0).size());
            normal=editor.render(0,false);
            try{assertTrue(red(pixel(normal.bitmap,u,v)));}finally{normal.recycle();}
            float hw=original.area.width()/2,hh=original.area.height()/2;
            RectF target=new RectF(.7f-hw,.65f-hh,.7f+hw,.65f+hh);
            editor.change(0,()->editor.editImage(0,original.id,target,90,false));
            normal=editor.render(0,false);
            try{
                assertTrue(white(pixel(normal.bitmap,u,v)));
                float dy=target.width()*normal.bitmap.getWidth()/normal.bitmap.getHeight()/4;
                assertTrue("red side rotated to top",red(pixel(normal.bitmap,.7f,.65f-dy)));
                assertTrue("blue side rotated to bottom",blue(pixel(normal.bitmap,.7f,.65f+dy)));
            }finally{normal.recycle();}
            editor.undo(0);assertEquals(.3f,editor.images(0).get(0).area.centerX(),.001f);
            editor.redo(0);assertEquals(90f,editor.images(0).get(0).angle,.001f);
            File exported=editor.exportTemp();
            try(PdfEditor reopened=new PdfEditor(context());InputStream in=new FileInputStream(exported)){
                reopened.open(in);
                PdfEditor.ImageItem saved=reopened.images(0).get(0);
                assertEquals(original.id,saved.id);assertEquals(.7f,saved.area.centerX(),.001f);
                assertEquals(.65f,saved.area.centerY(),.001f);assertEquals(90f,saved.angle,.001f);
                reopened.change(0,()->reopened.rotate(0,90));
                PdfEditor.ImageItem rotated=reopened.images(0).get(0);
                assertEquals(.35f,rotated.area.centerX(),.001f);
                assertEquals(.7f,rotated.area.centerY(),.001f);
                assertEquals(-180f,rotated.angle,.001f);
                reopened.change(0,()->reopened.editImage(0,rotated.id,rotated.area,rotated.angle,true));
                assertTrue(reopened.images(0).isEmpty());
                reopened.undo(0);assertEquals(1,reopened.images(0).size());
            }finally{exported.delete();}
        }
    }

    @Test public void originalTextKeepsFractionalSizeAndFitsNearMargin()throws Exception{
        context();byte[] bytes;
        try(PDDocument doc=new PDDocument();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            PDPage p=new PDPage(new PDRectangle(300,200));doc.addPage(p);
            float width=PDType1Font.HELVETICA.getStringWidth("Near margin")*12.5f*.75f/1000f;
            try(PDPageContentStream cs=new PDPageContentStream(doc,p)){
                cs.beginText();cs.setFont(PDType1Font.HELVETICA,12.5f);
                cs.setTextMatrix(new com.tom_roush.pdfbox.util.Matrix(.75f,0,0,.6f,300-width-.5f,150));
                cs.showText("Near margin");cs.endText();
            }
            doc.save(out);bytes=out.toByteArray();
        }
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(bytes));
            PdfEditor.Rendered r=editor.render(0,true);
            PdfEditor.TextRun original;
            try{original=r.runs.stream().filter(x->x.text.equals("Near margin"))
                    .findFirst().orElseThrow(AssertionError::new);}
            finally{r.recycle();}
            assertEquals(7.5f,original.fontSize,.02f);
            try{
                editor.change(0,()->editor.replace(0,original,
                    "A very long replacement that cannot possibly fit in the selected original line",0xff000000));
                fail("Expected width rejection");
            }catch(IOException expected){assertTrue(expected.getMessage().contains("长太多"));}
            assertFalse(editor.canUndo());
            editor.change(0,()->editor.replace(0,original,"Near border",0xff000000));
            r=editor.render(0,true);
            try{
                PdfEditor.TextRun edited=r.runs.stream().filter(x->x.text.equals("Near border"))
                    .findFirst().orElseThrow(AssertionError::new);
                assertEquals(original.fontSize,edited.fontSize,.02f);
                assertEquals(original.baselineX,edited.baselineX,.002f);
                assertEquals(original.baselineY,edited.baselineY,.002f);
                assertTrue(edited.bounds.right<=original.bounds.right+.002f);
                assertTrue(r.runs.stream().noneMatch(x->x.text.equals("Near margin")));
            }finally{r.recycle();}
            editor.undo(0);
            r=editor.render(0,true);
            try{assertTrue(r.runs.stream().anyMatch(x->x.text.equals("Near margin")));}
            finally{r.recycle();}
        }
    }


    private static final String FIXTURE_CJK =
        "AAEAAAAKAIAAAwAgT1MvMkWCR6sAAAEoAAAAYGNtYXB384EqAAABqAAAAJRnbHlmNibQYAAAAlwAAAIMaGVhZC/P4JkAAACsAAAA" +
        "NmhoZWEFKgG6AAAA5AAAACRobXR4A/cCXgAAAYgAAAAgbG9jYQObBDEAAAI8AAAAIG1heHAAEgAKAAABCAAAACBuYW1lRc/SrgAA" +
        "BGgAAAGwcG9zdOfGhmcAAAYYAAAAqAABAAAAAQAA6fbapV8PPPUAAQPoAAAAAOdZyNgAAAAA51nULwA8AAABzAKyAAAAAwACAAAA" +
        "AAAAAAEAAAMg/zgAAAImADwAWgHMAAEAAAAAAAAAAAAAAAAAAAABAAEAAAAPAAgAAgAAAAAAAgAAAAAAAAAAAAAAAAAAAAAAAwIm" +
        "AZAABQAEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACDAAAAAAAAAAAAAAAAPz8/PwBAACADqQMg/zgAAAMgAMgA" +
        "AAAAAAAAAAAAAAAAAAAgAAACJgA8AAAAQgBFAEgASwBOAFEAVABXAFoAXQBgADwAPAAAAAIAAAADAAAAFAADAAEAAAAUAAQAgAAA" +
        "ABwAEAADAAwAIABGAFAAYQBlAGwAcAByAHcA6QOpdSh6y///AAAAIABGAFAAYQBlAGwAbwByAHcA6QOpdSh6y////+H/vP+z/6P/" +
        "oP+a/5j/l/+T/yL8Y4rlhUMAAQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAATABMAJgA5AEwAXwByAIUAmACqALwAzgDg" +
        "APMBBgACADwAAAHMArIAAwAHAAAzMxEjEyE1ITxaWngBGP7oArL+SFoAAAIAQgAAAcwCsgADAAcAADMzESMTITUhQlpaeAES/u4C" +
        "sv5IWgAAAgBFAAABzAKyAAMABwAAMzMRIxMhNSFFWlp4AQ/+8QKy/khaAAACAEgAAAHMArIAAwAHAAAzMxEjEyE1IUhaWngBDP70" +
        "ArL+SFoAAAIASwAAAcwCsgADAAcAADMzESMTITUhS1paeAEJ/vcCsv5IWgAAAgBOAAABzAKyAAMABwAAMzMRIxMhNSFOWlp4AQb+" +
        "+gKy/khaAAACAFEAAAHMArIAAwAHAAAzMxEjEyE1IVFaWngBA/79ArL+SFoAAAIAVAAAAcwCsgADAAcAADMzESMTITUhVFpaeAEA" +
        "/wACsv5IWgAAAgBXAAABzAKyAAMABwAAMzMRIxMzNSNXWlp4/f0Csv5IWgAAAgBaAAABzAKyAAMABwAAMzMRIxMzNSNaWlp4+voC" +
        "sv5IWgAAAgBdAAABzAKyAAMABwAAMzMRIxMzNSNdWlp49/cCsv5IWgAAAgBgAAABzAKyAAMABwAAMzMRIxMzNSNgWlp49PQCsv5I" +
        "WgAAAgBCAAABzAKyAAMABwAAMzMRIxMhNSFCWlp4ARL+7gKy/khaAAACAEIAAAHMArIAAwAHAAAzMxEjEyE1IUJaWngBEv7uArL+" +
        "SFoAAAAADACWAAEAAAAAAAEAFgAAAAEAAAAAAAIABwAWAAEAAAAAAAMAGAAdAAEAAAAAAAQAHgA1AAEAAAAAAAUACwBTAAEAAAAA" +
        "AAYAGAAdAAMAAQQJAAEALABeAAMAAQQJAAIADgCKAAMAAQQJAAMAMACYAAMAAQQJAAQAPADIAAMAAQQJAAUAFgEEAAMAAQQJAAYA" +
        "MACYUGFwZXJGbG93IFRlc3QgRml4dHVyZVJlZ3VsYXJQYXBlckZsb3dGaXh0dXJlLVJlZ3VsYXJQYXBlckZsb3cgVGVzdCBGaXh0" +
        "dXJlIFJlZ3VsYXJWZXJzaW9uIDEuMABQAGEAcABlAHIARgBsAG8AdwAgAFQAZQBzAHQAIABGAGkAeAB0AHUAcgBlAFIAZQBnAHUA" +
        "bABhAHIAUABhAHAAZQByAEYAbABvAHcARgBpAHgAdAB1AHIAZQAtAFIAZQBnAHUAbABhAHIAUABhAHAAZQByAEYAbABvAHcAIABU" +
        "AGUAcwB0ACAARgBpAHgAdAB1AHIAZQAgAFIAZQBnAHUAbABhAHIAVgBlAHIAcwBpAG8AbgAgADEALgAwAAIAAAAAAAAAAAAAAAAA" +
        "AAAAAAAAAAAAAAAAAAAAAAAADwAAAAMBAgEDAQQBBQEGAQcBCAEJAQoBCwEMAQ0BDgd1bmkwMDQ2B3VuaTAwNTAHdW5pMDA2MQd1" +
        "bmkwMDY1B3VuaTAwNkMHdW5pMDA2Rgd1bmkwMDcwB3VuaTAwNzIHdW5pMDA3Nwd1bmkwMEU5B3VuaTAzQTkHdW5pNzUyOAd1bmk3" +
        "QUNC";

    private byte[] chineseSubsetFixture()throws Exception{
        byte[] full=Base64.decode(FIXTURE_CJK,Base64.DEFAULT);
        try(PDDocument doc=new PDDocument();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            PDPage page=new PDPage(new PDRectangle(400,300));doc.addPage(page);
            PDType0Font subset=PDType0Font.load(doc,new ByteArrayInputStream(full),true);
            try(PDPageContentStream cs=new PDPageContentStream(doc,page)){
                cs.beginText();cs.setFont(subset,18);cs.setNonStrokingColor(40,88,144);
                cs.newLineAtOffset(35,240);cs.showText("中文字体保真");cs.endText();
            }
            doc.save(out);return out.toByteArray();
        }
    }

    private PdfEditor.TextRun findText(PdfEditor editor,int page,String value)throws Exception{
        PdfEditor.Rendered r=editor.render(page,true);
        try{return r.runs.stream().filter(x->x.text.equals(value)).findFirst().orElseThrow(AssertionError::new);}
        finally{r.recycle();}
    }
    private int darkPixels(Bitmap bitmap,RectF bounds){
        int left=Math.max(0,(int)(bounds.left*bitmap.getWidth()));
        int right=Math.min(bitmap.getWidth(),(int)Math.ceil(bounds.right*bitmap.getWidth()));
        int top=Math.max(0,(int)(bounds.top*bitmap.getHeight()));
        int bottom=Math.min(bitmap.getHeight(),(int)Math.ceil(bounds.bottom*bitmap.getHeight()));
        int count=0;
        for(int y=top;y<bottom;y++)for(int x=left;x<right;x++){
            int color=bitmap.getPixel(x,y);
            if(Color.red(color)<160&&Color.green(color)<160&&Color.blue(color)<160)count++;
        }
        return count;
    }
    @Test public void repeatOriginalFontEditsManualLinesMoveAndReopen()throws Exception{
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(fixture()));
            PdfEditor.TextRun original=findText(editor,0,"Keep this text");
            editor.change(0,()->editor.replace(0,original,"First line\nSecond line",0xff000000));
            PdfEditor.TextRun first=findText(editor,0,"First line\nSecond line");
            assertNotNull(first.editId);
            assertEquals(original.fontSize,first.fontSize,.02f);
            assertTrue(first.bounds.height()>original.bounds.height());
            editor.change(0,()->editor.replace(0,first,"Again\n\nThird line",first.color));
            PdfEditor.TextRun second=findText(editor,0,"Again\n\nThird line");
            assertEquals(first.editId,second.editId);
            assertTrue(second.bounds.height()>first.bounds.height());
            editor.change(0,()->editor.moveText(0,second,.2f,.2f));
            PdfEditor.TextRun moved=findText(editor,0,second.text);
            assertEquals(second.editId,moved.editId);
            assertEquals(second.baselineX+.2f,moved.baselineX,.001f);
            assertEquals(second.baselineY+.2f,moved.baselineY,.001f);
            assertEquals(second.bounds.width(),moved.bounds.width(),.001f);
            PdfEditor.Rendered r=editor.render(0,true);
            try{
                assertTrue(darkPixels(r.bitmap,moved.bounds)>0);
                float advance=moved.bounds.height()/(2*TextBlockLayout.LINE_SPACING+1.15f)
                    *TextBlockLayout.LINE_SPACING;
                RectF firstLine=new RectF(moved.bounds.left,moved.bounds.top,moved.bounds.right,
                    moved.bounds.top+advance);
                RectF thirdLine=new RectF(firstLine);thirdLine.offset(0,2*advance);
                assertTrue("first line rendered",darkPixels(r.bitmap,firstLine)>0);
                assertTrue("third line rendered after blank line",darkPixels(r.bitmap,thirdLine)>0);
                assertEquals(0,darkPixels(r.bitmap,second.bounds));
                assertEquals(1,r.runs.stream().filter(x->moved.editId.equals(x.editId)).count());
                assertTrue(r.runs.stream().noneMatch(x->x.text.equals("Keep this text")));
            }finally{r.recycle();}
            editor.undo(0);
            assertEquals(second.baselineX,findText(editor,0,second.text).baselineX,.001f);
            editor.redo(0);
            assertEquals(moved.baselineX,findText(editor,0,moved.text).baselineX,.001f);
            File exported=editor.exportTemp();
            try(PdfEditor reopened=new PdfEditor(context());InputStream in=new FileInputStream(exported)){
                reopened.open(in);
                PdfEditor.TextRun saved=findText(reopened,0,moved.text);
                assertEquals(moved.editId,saved.editId);
                assertEquals(moved.baselineY,saved.baselineY,.001f);
                reopened.change(0,()->reopened.replace(0,saved,"Edit again\nOK",saved.color));
                PdfEditor.TextRun edited=findText(reopened,0,"Edit again\nOK");
                assertEquals(saved.editId,edited.editId);
                reopened.change(0,()->reopened.duplicate(0));
                PdfEditor.TextRun copied=findText(reopened,1,edited.text);
                reopened.change(1,()->reopened.replace(1,copied,"Copy",copied.color));
                findText(reopened,0,edited.text);findText(reopened,1,"Copy");
                PdfEditor.TextRun copy=findText(reopened,1,"Copy");
                reopened.change(1,()->reopened.replace(1,copy,"",copy.color));
                r=reopened.render(1,true);
                try{assertTrue(r.runs.stream().noneMatch(x->copy.editId.equals(x.editId)));}
                finally{r.recycle();}
                findText(reopened,0,edited.text);
            }finally{exported.delete();}
        }
    }
    @Test public void moveUnmodifiedOriginalAndRepeatLatinEdits()throws Exception{
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(fixture()));
            PdfEditor.TextRun raw=findText(editor,0,"Page 1");
            editor.change(0,()->editor.moveText(0,raw,.15f,.2f));
            PdfEditor.TextRun moved=findText(editor,0,"Page 1");
            assertNotNull(moved.editId);
            assertEquals(raw.baselineX+.15f,moved.baselineX,.001f);
            assertEquals(raw.baselineY+.2f,moved.baselineY,.001f);
            assertEquals(raw.color,moved.color);
            for(int k=0;k<12;k++){
                final PdfEditor.TextRun current=moved;final String next="Line "+k+"\nA";
                editor.change(0,()->editor.replace(0,current,next,current.color));
                moved=findText(editor,0,next);
                assertEquals(current.editId,moved.editId);
                assertEquals(current.fontSize,moved.fontSize,.001f);
            }
            PdfEditor.Rendered r=editor.render(0,true);
            try{
                assertEquals(2,r.runs.size()); // managed block + untouched original line
                assertTrue(r.runs.stream().anyMatch(x->x.text.equals("Keep this text")));
            }finally{r.recycle();}
            File exported=editor.exportTemp();
            try(PDDocument doc=PDDocument.load(exported)){
                PDFTextStripper stripper=new PDFTextStripper();stripper.setStartPage(1);stripper.setEndPage(1);
                String text=stripper.getText(doc);
                assertTrue(text.contains("Line 11"));assertFalse(text.contains("Page 1"));
                assertTrue(text.contains("Keep this text"));
            }finally{exported.delete();}
        }
    }

    @Test public void originalFontColorWeightAndProportionsAreRetained()throws Exception{
        context();byte[] bytes;
        try(PDDocument doc=new PDDocument();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            PDPage p=new PDPage(new PDRectangle(400,300));doc.addPage(p);
            try(PDPageContentStream cs=new PDPageContentStream(doc,p)){
                cs.beginText();cs.setFont(PDType1Font.HELVETICA_BOLD_OBLIQUE,14);
                cs.setNonStrokingColor(32,88,144);
                cs.setCharacterSpacing(.35f);cs.setWordSpacing(.5f);
                cs.setTextMatrix(new com.tom_roush.pdfbox.util.Matrix(.82f,0,.1f,.9f,30,240));
                cs.showText("Original bold");
                cs.setFont(PDType1Font.HELVETICA,14);
                cs.setTextMatrix(new com.tom_roush.pdfbox.util.Matrix(.82f,0,.1f,.9f,140,240));
                cs.showText("Normal");
                cs.endText();
            }
            doc.save(out);bytes=out.toByteArray();
        }
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(bytes));
            PdfEditor.TextRun original=findText(editor,0,"Original bold");
            PdfEditor.TextRun normal=findText(editor,0,"Normal");
            assertNotNull(original.style);assertNotNull(normal.style);
            assertEquals(0xff205890,original.color);
            assertTrue(original.style.colorVerified);
            assertFalse(original.style.same(normal.style));
            // A drawing-tool color must not override the original's color.
            editor.change(0,()->editor.replace(0,original,"Edited bold\nAgain",0xffff0000));
            PdfEditor.TextRun changed=findText(editor,0,"Edited bold\nAgain");
            assertNotNull(changed.style);assertTrue(original.style.same(changed.style));
            assertEquals(original.color,changed.color);
            assertEquals(original.fontSize,changed.fontSize,.001f);
            File exported=editor.exportTemp();
            try(PDDocument doc=PDDocument.load(exported)){
                final java.util.List<String> fonts=new java.util.ArrayList<>();
                final java.util.List<Integer> colors=new java.util.ArrayList<>();
                final java.util.List<float[]> matrices=new java.util.ArrayList<>();
                PDFTextStripper stripper=new PDFTextStripper(){
                    { TextPaintOperators.install(this); }
                    @Override protected void processTextPosition(com.tom_roush.pdfbox.text.TextPosition p){
                        if(p.getFont().getName().contains("BoldOblique")){
                            fonts.add(p.getFont().getName());
                            try{colors.add(getGraphicsState().getNonStrokingColor().toRGB()&0xffffff);}
                            catch(IOException e){throw new AssertionError(e);}
                            com.tom_roush.pdfbox.util.Matrix m=p.getTextMatrix();
                            matrices.add(new float[]{m.getScaleX(),m.getShearX(),m.getScaleY()});
                        }
                        super.processTextPosition(p);
                    }
                };
                String value=stripper.getText(doc);
                assertTrue(value.contains("Edited bold"));assertTrue(value.contains("Again"));
                assertTrue(value.contains("Normal"));assertFalse(value.contains("Original bold"));
                assertFalse(fonts.isEmpty());
                for(int color:colors)assertEquals(original.color&0xffffff,color);
                for(float[] m:matrices){
                    assertEquals(original.style.v[0]*original.fontSize,m[0],.03f);
                    assertEquals(original.style.v[2]*original.fontSize,m[1],.03f);
                    assertEquals(original.style.v[3]*original.fontSize,m[2],.03f);
                }
            }finally{exported.delete();}
            editor.undo(0);findText(editor,0,"Original bold");
            editor.redo(0);findText(editor,0,"Edited bold\nAgain");
        }
    }
    @Test public void missingGlyphDoesNotSilentlyChangeFontOrModifyPdf()throws Exception{
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(fixture()));
            PdfEditor.TextRun original=findText(editor,0,"Keep this text");
            assertNotNull(original.style);
            try{
                editor.change(0,()->editor.replace(0,original,"中文",0xff000000));
                fail("Helvetica must not be replaced by a CJK fallback");
            }catch(IOException expected){assertTrue(expected.getMessage().contains("原字体"));}
            assertFalse(editor.canUndo());
            PdfEditor.TextRun unchanged=findText(editor,0,original.text);
            assertTrue(original.style.same(unchanged.style));
            // The original UI selection is safe to reuse after snapshot rollback.
            editor.change(0,()->editor.replace(0,original,"Keep text",0xff000000));
            assertTrue(original.style.same(findText(editor,0,"Keep text").style));
        }
    }
    @Test public void embeddedChineseSubsetUsesOriginalGlyphs()throws Exception{
        context();byte[] bytes=chineseSubsetFixture();
        // Use a bundled deterministic CJK fixture instead of relying on the
        // emulator's system font subset generation, which varies by image.
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(bytes));
            PdfEditor.TextRun original=findText(editor,0,"中文字体保真");
            assertNotNull(original.style);
            editor.change(0,()->editor.replace(0,original,"字体中文\n保真",0xff000000));
            PdfEditor.TextRun changed=findText(editor,0,"字体中文\n保真");
            assertTrue(original.style.same(changed.style));assertEquals(original.color,changed.color);
            File exported=editor.exportTemp();
            try(PDDocument doc=PDDocument.load(exported)){
                String text=new PDFTextStripper().getText(doc);
                assertTrue(text.contains("字体中文"));assertTrue(text.contains("保真"));
                assertFalse(text.contains("中文字体保真"));
            }finally{exported.delete();}
        }
    }
}
