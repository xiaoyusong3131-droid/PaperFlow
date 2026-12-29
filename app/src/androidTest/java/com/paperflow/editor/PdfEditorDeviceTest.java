package com.paperflow.editor;

import android.content.Context;
import android.graphics.RectF;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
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
            editor.change(0,()->editor.replace(0,selected,"Updated",18,0xff26354d));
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
}
