package com.paperflow.editor;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.common.PDStream;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static org.junit.Assert.*;

/**
 * Real PDF color regression. The expected components are literals from the
 * fixture, not values read by the same potentially faulty text extractor.
 * Also compare actual rendered pixels before editing, after editing and
 * after exporting/reopening, independently of the style metadata.
 */
@RunWith(AndroidJUnit4.class)
public class OriginalColorDeviceTest {
    private static COSName key(String s){return COSName.getPDFName(s);}
    private Context context(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        PDFBoxResourceLoader.init(c);return c;
    }
    private static byte[] fixture(String commands)throws Exception{
        try(PDDocument doc=new PDDocument();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            PDPage page=new PDPage(new PDRectangle(400,400));doc.addPage(page);
            PDResources resources=new PDResources();page.setResources(resources);
            resources.put(key("F1"),PDType1Font.HELVETICA_BOLD);
            resources.put(key("RGB1"),PDDeviceRGB.INSTANCE);
            PDExtendedGraphicsState alpha=new PDExtendedGraphicsState();
            alpha.setNonStrokingAlphaConstant(.55f);
            alpha.setStrokingAlphaConstant(.7f);
            resources.put(key("Alpha"),alpha);
            PDStream stream=new PDStream(doc);
            try(OutputStream content=stream.createOutputStream()){
                content.write(commands.getBytes(StandardCharsets.US_ASCII));
            }
            page.setContents(stream);doc.save(out);return out.toByteArray();
        }
    }
    private static String text(String value,int x,int y,int mode){
        return "BT /F1 28 Tf "+mode+" Tr 1 0 0 1 "+x+" "+y+" Tm ("+value+") Tj ET\n";
    }
    private static PdfEditor.TextRun find(PdfEditor.Rendered r,String value){
        return r.runs.stream().filter(x->x.text.equals(value)).findFirst()
            .orElseThrow(()->new AssertionError("Missing text: "+value));
    }
    private static void assertComponents(PdfEditor.TextRun run,String which,String space,float... values){
        assertNotNull("Original style must be captured",run.style);
        assertTrue("New paint capture must be verified",run.style.colorVerified);
        COSDictionary style=run.style.save();
        COSDictionary color=(COSDictionary)style.getDictionaryObject(key(which));
        assertEquals(space,color.getString(key("Space")));
        COSArray a=(COSArray)color.getDictionaryObject(key("Values"));
        assertEquals(values.length,a.size());
        for(int i=0;i<values.length;i++)
            assertEquals("Original "+which+" component "+i,values[i],
                ((COSNumber)a.getObject(i)).floatValue(),.00001f);
    }
    // Find a fully covered ink pixel inside the first H. A long unchanged
    // prefix keeps the glyph and position identical across text replacement.
    private static int ink(Bitmap b,int x,int y){
        int left=Math.round(x*b.getWidth()/400f),right=Math.round((x+18)*b.getWidth()/400f);
        int top=Math.round((400-y-24)*b.getHeight()/400f),
            bottom=Math.round((400-y+2)*b.getHeight()/400f);
        int best=Color.WHITE,score=765,count=0;
        for(int py=top;py<bottom;py++)for(int px=left;px<right;px++){
            int c=b.getPixel(px,py),sum=Color.red(c)+Color.green(c)+Color.blue(c);
            if(sum<750)count++;
            if(sum<score){score=sum;best=c;}
        }
        assertTrue("Text must really render, not be blank",count>30);
        return best;
    }
    private static void assertPixel(int expected,int actual){
        assertEquals("Rendered red",Color.red(expected),Color.red(actual),2);
        assertEquals("Rendered green",Color.green(expected),Color.green(actual),2);
        assertEquals("Rendered blue",Color.blue(expected),Color.blue(actual),2);
    }
    private void roundTrip(String commands,int mode,String space,float[] components,
                           float fillAlpha,float strokeAlpha)throws Exception{
        context();
        byte[] bytes=fixture(commands+"\n1.2 w\n"+text("HHHH",30,300,mode));
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(bytes));
            PdfEditor.Rendered before=editor.render(0,true);
            PdfEditor.TextRun original;int expected;
            String which=mode==1?"Stroke":"Fill";
            try{
                original=find(before,"HHHH");expected=ink(before.bitmap,30,300);
                assertComponents(original,which,space,components);
                assertEquals(fillAlpha,original.style.v[16],.00001f);
                assertEquals(strokeAlpha,original.style.v[17],.00001f);
                assertEquals(1.2f,original.style.v[11],.00001f);
            }finally{before.recycle();}
            editor.change(0,()->editor.replace(0,original,"HHHHH",Color.MAGENTA));
            PdfEditor.Rendered after=editor.render(0,true);
            try{
                PdfEditor.TextRun edited=find(after,"HHHHH");
                assertComponents(edited,which,space,components);
                assertEquals(original.color,edited.color);
                assertTrue(original.style.same(edited.style));
                assertPixel(expected,ink(after.bitmap,30,300));
                assertFalse(after.runs.stream().anyMatch(r->r.text.equals("HHHH")));
            }finally{after.recycle();}
            editor.undo(0);
            PdfEditor.Rendered undo=editor.render(0,true);
            try{find(undo,"HHHH");assertPixel(expected,ink(undo.bitmap,30,300));}
            finally{undo.recycle();}
            editor.redo(0);
            File exported=editor.exportTemp();
            try(PdfEditor reopened=new PdfEditor(context());InputStream in=new FileInputStream(exported)){
                reopened.open(in);
                PdfEditor.Rendered r=reopened.render(0,true);
                PdfEditor.TextRun saved;
                try{
                    saved=find(r,"HHHHH");assertComponents(saved,which,space,components);
                    assertPixel(expected,ink(r.bitmap,30,300));
                }finally{r.recycle();}
                reopened.change(0,()->reopened.replace(0,saved,"HHHHHH",Color.BLACK));
                r=reopened.render(0,true);
                try{
                    assertComponents(find(r,"HHHHHH"),which,space,components);
                    assertPixel(expected,ink(r.bitmap,30,300));
                }finally{r.recycle();}
            }finally{exported.delete();}
        }
    }
    @Test public void directGrayAndRgbFillAndStroke()throws Exception{
        roundTrip(".25 g",0,"DeviceGray",new float[]{.25f},1,1);
        roundTrip(".4 G",1,"DeviceGray",new float[]{.4f},1,1);
        roundTrip(".15 .35 .65 rg",0,"DeviceRGB",new float[]{.15f,.35f,.65f},1,1);
        roundTrip(".65 .2 .35 RG",1,"DeviceRGB",new float[]{.65f,.2f,.35f},1,1);
    }
    @Test public void directCmykFillAndStroke()throws Exception{
        roundTrip(".1 .5 .3 .2 k",0,"DeviceCMYK",new float[]{.1f,.5f,.3f,.2f},1,1);
        roundTrip(".6 .1 .3 .1 K",1,"DeviceCMYK",new float[]{.6f,.1f,.3f,.1f},1,1);
    }
    @Test public void explicitCmykColorSpaceSelection()throws Exception{
        roundTrip("/DeviceCMYK cs .1 .5 .3 .2 sc",0,"DeviceCMYK",
            new float[]{.1f,.5f,.3f,.2f},1,1);
        roundTrip("/DeviceCMYK CS .6 .1 .3 .1 SC",1,"DeviceCMYK",
            new float[]{.6f,.1f,.3f,.1f},1,1);
    }
    @Test public void explicitColorSpaceOperators()throws Exception{
        roundTrip("/DeviceGray cs .32 sc",0,"DeviceGray",new float[]{.32f},1,1);
        roundTrip("/DeviceGray CS .45 SC",1,"DeviceGray",new float[]{.45f},1,1);
        roundTrip("/RGB1 cs .2 .4 .6 scn",0,"DeviceRGB",new float[]{.2f,.4f,.6f},1,1);
        roundTrip("/RGB1 CS .6 .4 .2 SCN",1,"DeviceRGB",new float[]{.6f,.4f,.2f},1,1);
    }
    @Test public void opacityIsNotMistakenForBlackInk()throws Exception{
        roundTrip("0 g /Alpha gs",0,"DeviceGray",new float[]{0},.55f,.7f);
        roundTrip(".1 .3 .5 RG /Alpha gs",1,"DeviceRGB",new float[]{.1f,.3f,.5f},.55f,.7f);
    }
    @Test public void restoredGraphicsStateAndAdjacentColorsRemainSeparate()throws Exception{
        context();
        byte[] bytes=fixture(".3 g\nq 1 0 0 rg /Alpha gs\n"+text("RED",30,180,0)+
            "Q\n"+text("HHHH",30,300,0)+"0 0 1 rg\n"+text("BLUE",120,300,0));
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(bytes));
            PdfEditor.Rendered r=editor.render(0,true);
            PdfEditor.TextRun original;int gray,red,blue;
            try{
                original=find(r,"HHHH");assertComponents(original,"Fill","DeviceGray",.3f);
                assertEquals(1f,original.style.v[16],.00001f);
                assertComponents(find(r,"RED"),"Fill","DeviceRGB",1,0,0);
                assertComponents(find(r,"BLUE"),"Fill","DeviceRGB",0,0,1);
                gray=ink(r.bitmap,30,300);red=ink(r.bitmap,30,180);blue=ink(r.bitmap,120,300);
            }finally{r.recycle();}
            editor.change(0,()->editor.replace(0,original,"HHH",Color.BLACK));
            r=editor.render(0,true);
            try{
                assertComponents(find(r,"HHH"),"Fill","DeviceGray",.3f);
                assertPixel(gray,ink(r.bitmap,30,300));
                assertPixel(red,ink(r.bitmap,30,180));
                assertPixel(blue,ink(r.bitmap,120,300));
            }finally{r.recycle();}
        }
    }
    @Test public void fillAndStrokeColorsAreBothPreserved()throws Exception{
        context();
        byte[] bytes=fixture(".25 g .55 .15 .3 RG /Alpha gs 1.2 w\n"+text("HHHH",30,300,2));
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(bytes));
            PdfEditor.Rendered r=editor.render(0,true);
            PdfEditor.TextRun original;int expected;
            try{
                original=find(r,"HHHH");expected=ink(r.bitmap,30,300);
                assertComponents(original,"Fill","DeviceGray",.25f);
                assertComponents(original,"Stroke","DeviceRGB",.55f,.15f,.3f);
                assertEquals(2f,original.style.v[10],.00001f);
            }finally{r.recycle();}
            editor.change(0,()->editor.replace(0,original,"HHHHH",Color.BLACK));
            r=editor.render(0,true);
            try{
                PdfEditor.TextRun edited=find(r,"HHHHH");
                assertComponents(edited,"Fill","DeviceGray",.25f);
                assertComponents(edited,"Stroke","DeviceRGB",.55f,.15f,.3f);
                assertTrue(original.style.same(edited.style));
                assertPixel(expected,ink(r.bitmap,30,300));
            }finally{r.recycle();}
        }
    }
    @Test public void appCmykCompatibilitySpaceRetainsFourComponents()throws Exception{
        PaperFlowDeviceCMYK cmyk=PaperFlowDeviceCMYK.INSTANCE;
        assertEquals("DeviceCMYK",cmykName(cmyk));
        assertEquals(COSName.DEVICECMYK,cmyk.getCOSObject());
        assertEquals(4,cmyk.getNumberOfComponents());
        assertArrayEquals(new float[]{0,1,0,1,0,1,0,1},cmyk.getDefaultDecode(8),0);
        assertArrayEquals(new float[]{.72f,.4f,.56f},
            cmyk.toRGB(new float[]{.1f,.5f,.3f,.2f}),.00001f);
        assertArrayEquals(new float[]{0,0,0},cmyk.toRGB(new float[]{1,1,1,0}),0);
        assertArrayEquals(new float[]{0,0,0},cmyk.toRGB(new float[]{0,0,0,1}),0);
        assertEquals(4,cmyk.getInitialColor().getComponents().length);
    }
    private static String cmykName(PaperFlowDeviceCMYK cmyk){return cmyk.getName();}
    @Test public void cmykShorthandOperatorsSetFourComponentGraphicsState()throws Exception{
        context();
        byte[] bytes=fixture(".1 .5 .3 .2 k\n"+text("FILL",30,300,0)+
            ".6 .1 .3 .1 K\n"+text("STROKE",30,180,1));
        try(PDDocument doc=PDDocument.load(new ByteArrayInputStream(bytes))){
            final boolean[] seen={false,false};
            PDFTextStripper probe=new PDFTextStripper(){
                { TextPaintOperators.install(this); }
                @Override protected void processOperator(Operator op,List<COSBase> operands)throws IOException{
                    super.processOperator(op,operands);
                    if("k".equals(op.getName())){
                        assertTrue(getGraphicsState().getNonStrokingColor().getColorSpace() instanceof PaperFlowDeviceCMYK);
                        assertEquals(4,getGraphicsState().getNonStrokingColor().getComponents().length);
                        seen[0]=true;
                    }else if("K".equals(op.getName())){
                        assertTrue(getGraphicsState().getStrokingColor().getColorSpace() instanceof PaperFlowDeviceCMYK);
                        assertEquals(4,getGraphicsState().getStrokingColor().getComponents().length);
                        seen[1]=true;
                    }
                }
            };
            probe.getText(doc);
            assertTrue("k must set DeviceCMYK",seen[0]);
            assertTrue("K must set DeviceCMYK",seen[1]);
        }
    }
    @Test public void oldMetadataIsNotMarkedAsVerified()throws Exception{
        context();
        try(PdfEditor editor=new PdfEditor(context())){
            editor.open(new ByteArrayInputStream(fixture(".3 g\n"+text("HHHH",30,300,0))));
            PdfEditor.Rendered r=editor.render(0,true);
            try{
                COSDictionary style=find(r,"HHHH").style.save();
                style.removeItem(key("ColorVerified"));
                assertFalse(OriginalFontStyle.read(style).colorVerified);
            }finally{r.recycle();}
        }
    }
}
