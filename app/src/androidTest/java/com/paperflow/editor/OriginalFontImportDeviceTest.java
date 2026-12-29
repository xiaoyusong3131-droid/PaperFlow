package com.paperflow.editor;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.nio.file.Files;
import static org.junit.Assert.*;

/** Uses the emulator's complete Roboto TTF to exercise subset-font recovery. */
@RunWith(AndroidJUnit4.class)
public class OriginalFontImportDeviceTest {
    private Context context(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        PDFBoxResourceLoader.init(c);return c;
    }
    private static PdfEditor.TextRun find(PdfEditor editor,String value)throws Exception{
        PdfEditor.Rendered r=editor.render(0,true);
        try{
            return r.runs.stream().filter(x->x.text.equals(value)).findFirst()
                .orElseThrow(()->new AssertionError("Missing text: "+value));
        }finally{r.recycle();}
    }
    private byte[] subsetPdf(byte[] fullFont)throws Exception{
        try(PDDocument doc=new PDDocument();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            PDPage page=new PDPage(new PDRectangle(400,300));doc.addPage(page);
            PDType0Font subset=PDType0Font.load(doc,new ByteArrayInputStream(fullFont),true);
            try(PDPageContentStream cs=new PDPageContentStream(doc,page)){
                cs.beginText();cs.setFont(subset,18);cs.setNonStrokingColor(42,91,136);
                cs.newLineAtOffset(30,230);cs.showText("PaperFlow");
                cs.newLineAtOffset(0,-32);cs.showText("Flow");cs.endText();
            }
            doc.save(out);return out.toByteArray();
        }
    }
    @Test public void importMatchingFullFontAndKeepAddingGlyphsAfterReopen()throws Exception{
        context();
        File regular=new File("/system/fonts/Roboto-Regular.ttf");
        File bold=new File("/system/fonts/Roboto-Bold.ttf");
        assertTrue("Android emulator must provide Roboto-Regular.ttf",regular.isFile());
        assertTrue("Android emulator must provide Roboto-Bold.ttf",bold.isFile());
        byte[] full=Files.readAllBytes(regular.toPath());
        byte[] wrong=Files.readAllBytes(bold.toPath());
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(subsetPdf(full)));
            PdfEditor.TextRun original=find(editor,"PaperFlow");
            assertNotNull(original.style);
            assertTrue(original.style.embedded);
            String baseName=OriginalFontStyle.normalizedPostScriptName(original.style.fontName);

            // The subset only contains the characters originally used.
            try{
                editor.change(0,()->editor.replace(0,original,"PaperFlowΩ",original.color));
                fail("Subset font should reject an unembedded glyph");
            }catch(IOException expected){
                assertTrue(expected.getMessage().contains("原字体"));
            }
            assertFalse(editor.canUndo());

            // Same family name but wrong weight must be rejected before committing.
            try{
                editor.change(0,()->editor.replaceWithFullFont(0,original,"PaperFlowΩ",wrong));
                fail("Roboto Bold must not be accepted for a Roboto Regular subset");
            }catch(IOException expected){
                assertTrue(expected.getMessage().contains("字体不匹配"));
            }
            assertFalse(editor.canUndo());

            editor.change(0,()->editor.replaceWithFullFont(0,original,"PaperFlowΩ",full));
            PdfEditor.TextRun edited=find(editor,"PaperFlowΩ");
            assertNotNull(edited.style);
            assertEquals(baseName,OriginalFontStyle.normalizedPostScriptName(edited.style.fontName));
            assertTrue(edited.style.embedded);
            assertEquals(original.color,edited.color);
            assertEquals(original.fontSize,edited.fontSize,.001f);

            // The full font resource is page-scoped. A second original block
            // with the same subset font should reuse it without asking again.
            PdfEditor.TextRun secondOriginal=find(editor,"Flow");
            editor.change(0,()->editor.replace(0,secondOriginal,"FlowΩ",secondOriginal.color));
            PdfEditor.TextRun secondEdited=find(editor,"FlowΩ");
            assertEquals("Imported full font should be reused on the same page",
                edited.style.fontKey,secondEdited.style.fontKey);

            File exported=editor.exportTemp();
            try(PDDocument saved=PDDocument.load(exported)){
                COSName resource=COSName.getPDFName(edited.style.fontKey);
                assertTrue(saved.getPage(0).getResources().getFont(resource) instanceof PDType0Font);
                PDType0Font embedded=(PDType0Font)saved.getPage(0).getResources().getFont(resource);
                assertTrue(embedded.isEmbedded());
                String extracted=new PDFTextStripper().getText(saved);
                assertTrue(extracted.contains("PaperFlowΩ"));
                assertTrue(extracted.contains("FlowΩ"));
            }finally{exported.delete();}

            File second=editor.exportTemp();
            try(PdfEditor reopened=new PdfEditor(context());InputStream in=new FileInputStream(second)){
                reopened.open(in);
                PdfEditor.TextRun saved=find(reopened,"PaperFlowΩ");
                PdfEditor.TextRun savedSecond=find(reopened,"FlowΩ");
                assertEquals(saved.style.fontKey,savedSecond.style.fontKey);
                assertEquals(baseName,OriginalFontStyle.normalizedPostScriptName(saved.style.fontName));
                reopened.change(0,()->reopened.replace(0,saved,"PaperFlowΩé",saved.color));
                PdfEditor.TextRun extended=find(reopened,"PaperFlowΩé");
                assertEquals(saved.style.fontKey,extended.style.fontKey);
                File third=reopened.exportTemp();
                try(PDDocument doc=PDDocument.load(third)){
                    String extracted=new PDFTextStripper().getText(doc);
                    assertTrue(extracted.contains("PaperFlowΩé"));
                }finally{third.delete();}
            }finally{second.delete();}
        }
    }
}
