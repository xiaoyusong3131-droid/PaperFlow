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
import android.util.Base64;
import static org.junit.Assert.*;

/** Uses original deterministic synthetic TrueType fixtures, independent of Android system fonts. */
@RunWith(AndroidJUnit4.class)
public class OriginalFontImportDeviceTest {
    private static final String FIXTURE_REGULAR =
        "AAEAAAAKAIAAAwAgT1MvMkWCR6sAAAEoAAAAYGNtYXACuAY+AAABpAAAAIRnbHlmrPNHMAAAAkQAAAHAaGVhZC/R1UIAAACsAAAA" +
        "NmhoZWEFKgG6AAAA5AAAACRobXR4A7sCIgAAAYgAAAAcbG9jYQKoAysAAAIoAAAAHG1heHAAEAAKAAABCAAAACBuYW1lRc/SrgAA" +
        "BAQAAAGwcG9zdGlWMw0AAAW0AAAAlAABAAAAAQAA5hOkM18PPPUAAwPoAAAAAOdZyNgAAAAA51nI2AA8AAABzAKyAAAAAwACAAAA" +
        "AAAAAAEAAAMg/zgAAAImADwAWgHMAAEAAAAAAAAAAAAAAAAAAAABAAEAAAANAAgAAgAAAAAAAgAAAAAAAAAAAAAAAAAAAAAAAwIm" +
        "AZAABQAEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACDAAAAAAAAAAAAAAAAPz8/PwBAACADqQMg/zgAAAMgAMgA" +
        "AAAAAAAAAAAAAAAAAAAgAAACJgA8AAAAQgBFAEgASwBOAFEAVABXAFoAXQBgAAAAAgAAAAMAAAAUAAMAAQAAABQABABwAAAAGAAQ" +
        "AAMACAAgAEYAUABhAGUAbABwAHIAdwDpA6n//wAAACAARgBQAGEAZQBsAG8AcgB3AOkDqf///+H/vP+z/6P/oP+a/5j/l/+T/yL8" +
        "YwABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAEwATACYAOQBMAF8AcgCFAJgAqgC8AM4A4AACADwAAAHMArIAAwAHAAAzMxEj" +
        "EyE1ITxaWngBGP7oArL+SFoAAAIAQgAAAcwCsgADAAcAADMzESMTITUhQlpaeAES/u4Csv5IWgAAAgBFAAABzAKyAAMABwAAMzMR" +
        "IxMhNSFFWlp4AQ/+8QKy/khaAAACAEgAAAHMArIAAwAHAAAzMxEjEyE1IUhaWngBDP70ArL+SFoAAAIASwAAAcwCsgADAAcAADMz" +
        "ESMTITUhS1paeAEJ/vcCsv5IWgAAAgBOAAABzAKyAAMABwAAMzMRIxMhNSFOWlp4AQb++gKy/khaAAACAFEAAAHMArIAAwAHAAAz" +
        "MxEjEyE1IVFaWngBA/79ArL+SFoAAAIAVAAAAcwCsgADAAcAADMzESMTITUhVFpaeAEA/wACsv5IWgAAAgBXAAABzAKyAAMABwAA" +
        "MzMRIxMzNSNXWlp4/f0Csv5IWgAAAgBaAAABzAKyAAMABwAAMzMRIxMzNSNaWlp4+voCsv5IWgAAAgBdAAABzAKyAAMABwAAMzMR" +
        "IxMzNSNdWlp49/cCsv5IWgAAAgBgAAABzAKyAAMABwAAMzMRIxMzNSNgWlp49PQCsv5IWgAAAAAMAJYAAQAAAAAAAQAWAAAAAQAA" +
        "AAAAAgAHABYAAQAAAAAAAwAYAB0AAQAAAAAABAAeADUAAQAAAAAABQALAFMAAQAAAAAABgAYAB0AAwABBAkAAQAsAF4AAwABBAkA" +
        "AgAOAIoAAwABBAkAAwAwAJgAAwABBAkABAA8AMgAAwABBAkABQAWAQQAAwABBAkABgAwAJhQYXBlckZsb3cgVGVzdCBGaXh0dXJl" +
        "UmVndWxhclBhcGVyRmxvd0ZpeHR1cmUtUmVndWxhclBhcGVyRmxvdyBUZXN0IEZpeHR1cmUgUmVndWxhclZlcnNpb24gMS4wAFAA" +
        "YQBwAGUAcgBGAGwAbwB3ACAAVABlAHMAdAAgAEYAaQB4AHQAdQByAGUAUgBlAGcAdQBsAGEAcgBQAGEAcABlAHIARgBsAG8AdwBG" +
        "AGkAeAB0AHUAcgBlAC0AUgBlAGcAdQBsAGEAcgBQAGEAcABlAHIARgBsAG8AdwAgAFQAZQBzAHQAIABGAGkAeAB0AHUAcgBlACAA" +
        "UgBlAGcAdQBsAGEAcgBWAGUAcgBzAGkAbwBuACAAMQAuADAAAgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAANAAAAAwEC" +
        "AQMBBAEFAQYBBwEIAQkBCgELAQwHdW5pMDA0Ngd1bmkwMDUwB3VuaTAwNjEHdW5pMDA2NQd1bmkwMDZDB3VuaTAwNkYHdW5pMDA3" +
        "MAd1bmkwMDcyB3VuaTAwNzcHdW5pMDBFOQd1bmkwM0E5";
    private static final String FIXTURE_BOLD =
        "AAEAAAAKAIAAAwAgT1MvMkauR4sAAAEoAAAAYGNtYXACuAY+AAABpAAAAIRnbHlmEWxF8wAAAkQAAAGwaGVhZC/S1UIAAACsAAAA" +
        "NmhoZWEFKgG6AAAA5AAAACRobXR4A7sCIgAAAYgAAAAcbG9jYQKIAwYAAAIoAAAAHG1heHAAEAAKAAABCAAAACBuYW1ljiRBDAAA" +
        "A/QAAAGVcG9zdGlWMw0AAAWMAAAAlAABAAAAAQAAil7K3l8PPPUAAwPoAAAAAOdZyNgAAAAA51nI2AA8AAABzAKyAAEAAwACAAAA" +
        "AAAAAAEAAAMg/zgAAAImADwAWgHMAAEAAAAAAAAAAAAAAAAAAAABAAEAAAANAAgAAgAAAAAAAgAAAAAAAAAAAAAAAAAAAAAAAwIm" +
        "ArwABQAEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACDAAAAAAAAAAAAAAAAPz8/PwAgACADqQMg/zgAAAMgAMgA" +
        "AAAAAAAAAAAAAAAAAAAgAAACJgA8AAAAQgBFAEgASwBOAFEAVABXAFoAXQBgAAAAAgAAAAMAAAAUAAMAAQAAABQABABwAAAAGAAQ" +
        "AAMACAAgAEYAUABhAGUAbABwAHIAdwDpA6n//wAAACAARgBQAGEAZQBsAG8AcgB3AOkDqf///+H/vP+z/6P/oP+a/5j/l/+T/yL8" +
        "YwABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAEgASACQANgBIAFoAbAB+AJAAogC0AMYA2AACADwAAAHMArIAAwAHAAAzMxEj" +
        "EzM1IzygoL7S0gKy/khaAAACAEIAAAHMArIAAwAHAAAzMxEjEzM1I0KgoL7MzAKy/khaAAACAEUAAAHMArIAAwAHAAAzMxEjEzM1" +
        "I0WgoL7JyQKy/khaAAACAEgAAAHMArIAAwAHAAAzMxEjEzM1I0igoL7GxgKy/khaAAACAEsAAAHMArIAAwAHAAAzMxEjEzM1I0ug" +
        "oL7DwwKy/khaAAACAE4AAAHMArIAAwAHAAAzMxEjEzM1I06goL7AwAKy/khaAAACAFEAAAHMArIAAwAHAAAzMxEjEzM1I1GgoL69" +
        "vQKy/khaAAACAFQAAAHMArIAAwAHAAAzMxEjEzM1I1SgoL66ugKy/khaAAACAFcAAAHMArIAAwAHAAAzMxEjEzM1I1egoL63twKy" +
        "/khaAAACAFoAAAHMArIAAwAHAAAzMxEjEzM1I1qgoL60tAKy/khaAAACAF0AAAHMArIAAwAHAAAzMxEjEzM1I12goL6xsQKy/kha" +
        "AAACAGAAAAHMArIAAwAHAAAzMxEjEzM1I2CgoL6urgKy/khaAAAAAAwAlgABAAAAAAABABYAAAABAAAAAAACAAQAFgABAAAAAAAD" +
        "ABUAGgABAAAAAAAEABsALwABAAAAAAAFAAsASgABAAAAAAAGABUAGgADAAEECQABACwAVQADAAEECQACAAgAgQADAAEECQADACoA" +
        "iQADAAEECQAEADYAswADAAEECQAFABYA6QADAAEECQAGACoAiVBhcGVyRmxvdyBUZXN0IEZpeHR1cmVCb2xkUGFwZXJGbG93Rml4" +
        "dHVyZS1Cb2xkUGFwZXJGbG93IFRlc3QgRml4dHVyZSBCb2xkVmVyc2lvbiAxLjAAUABhAHAAZQByAEYAbABvAHcAIABUAGUAcwB0" +
        "ACAARgBpAHgAdAB1AHIAZQBCAG8AbABkAFAAYQBwAGUAcgBGAGwAbwB3AEYAaQB4AHQAdQByAGUALQBCAG8AbABkAFAAYQBwAGUA" +
        "cgBGAGwAbwB3ACAAVABlAHMAdAAgAEYAaQB4AHQAdQByAGUAIABCAG8AbABkAFYAZQByAHMAaQBvAG4AIAAxAC4AMAAAAAACAAAA" +
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA0AAAADAQIBAwEEAQUBBgEHAQgBCQEKAQsBDAd1bmkwMDQ2B3VuaTAwNTAHdW5p" +
        "MDA2MQd1bmkwMDY1B3VuaTAwNkMHdW5pMDA2Rgd1bmkwMDcwB3VuaTAwNzIHdW5pMDA3Nwd1bmkwMEU5B3VuaTAzQTk=";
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
    @Test public void fullFontChineseGlyphsAndMissingGlyphRollback()throws Exception{
        context();
        byte[] full=Base64.decode(FIXTURE_CJK,Base64.DEFAULT);
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(subsetPdf(full)));
            PdfEditor.TextRun original=find(editor,"PaperFlow");
            try{
                editor.change(0,()->editor.replaceWithFullFont(0,original,"PaperFlow用立器",full));
                fail("A genuinely missing glyph must not be silently accepted");
            }catch(IOException expected){assertTrue(expected.getMessage().contains("器"));}
            assertFalse(editor.canUndo());
            editor.change(0,()->editor.replaceWithFullFont(0,original,"PaperFlow用立",full));
            find(editor,"PaperFlow用立");
            File saved=editor.exportTemp();
            try(PDDocument doc=PDDocument.load(saved)){
                assertTrue(new PDFTextStripper().getText(doc).contains("PaperFlow用立"));
            }finally{saved.delete();}
        }
    }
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
        byte[] full=Base64.decode(FIXTURE_REGULAR, Base64.DEFAULT);
        byte[] wrong=Base64.decode(FIXTURE_BOLD, Base64.DEFAULT);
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
                fail("Bold fixture must not be accepted for a Regular subset");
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
