package com.paperflow.editor;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ConversionDeviceTest {
    private Context context(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        PDFBoxResourceLoader.init(c);return c;
    }
    private File png(Context c,int color,int w,int h)throws IOException{
        File f=File.createTempFile("paperflow-image-fixture-",".png",c.getCacheDir());
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try{
            b.eraseColor(color);
            try(OutputStream out=new FileOutputStream(f)){assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,out));}
        }finally{b.recycle();}
        return f;
    }
    @Test public void imagesConvertInChosenOrderAndRotation()throws Exception{
        Context c=context();
        File red=png(c,Color.RED,60,120),blue=png(c,Color.BLUE,60,120),
            out=File.createTempFile("paperflow-image-output-",".pdf",c.getCacheDir());
        try{
            List<ImagePdfConverter.Item> items=Arrays.asList(
                new ImagePdfConverter.Item(Uri.fromFile(blue),0),
                new ImagePdfConverter.Item(Uri.fromFile(red),90));
            ImagePdfConverter.convert(c.getContentResolver(),items,new ImagePdfConverter.Options(3,0,2,0),
                out,c.getCacheDir(),null);
            try(PDDocument doc=PDDocument.load(out)){
                assertEquals(2,doc.getNumberOfPages());
                assertTrue(doc.getPage(0).getMediaBox().getWidth()<doc.getPage(0).getMediaBox().getHeight());
                assertTrue(doc.getPage(1).getMediaBox().getWidth()>doc.getPage(1).getMediaBox().getHeight());
            }
            try(PdfEditor editor=new PdfEditor(c);InputStream in=new FileInputStream(out)){
                editor.open(in);assertEquals(2,editor.count());
                for(int i=0;i<2;i++){
                    PdfEditor.Rendered r=editor.render(i,false);
                    try{
                        int pixel=r.bitmap.getPixel(r.bitmap.getWidth()/2,r.bitmap.getHeight()/2);
                        if(i==0)assertTrue("first page should be blue",Color.blue(pixel)>200&&Color.red(pixel)<60);
                        else assertTrue("second page should be red",Color.red(pixel)>200&&Color.blue(pixel)<60);
                    }finally{r.recycle();}
                }
            }
        }finally{red.delete();blue.delete();out.delete();}
    }
    @Test public void cancellationDoesNotProducePartialPdf()throws Exception{
        Context c=context();
        File image=png(c,Color.GREEN,60,120),out=File.createTempFile("paperflow-cancel-",".pdf",c.getCacheDir());
        try{
            ConversionSession session=new ConversionSession();
            List<ImagePdfConverter.Item> items=Arrays.asList(
                new ImagePdfConverter.Item(Uri.fromFile(image),0),
                new ImagePdfConverter.Item(Uri.fromFile(image),90));
            try{
                ImagePdfConverter.convert(c.getContentResolver(),items,new ImagePdfConverter.Options(0,0,0,0),
                    out,c.getCacheDir(),(done,total)->{if(done==1)assertTrue(session.cancel());},session);
                fail("cancelled conversion should not complete");
            }catch(InterruptedIOException expected){assertTrue(session.isCancelled());}
            assertEquals("no partial output on cancellation",0L,out.length());
        }finally{image.delete();out.delete();}
    }
    private void zipPart(ZipOutputStream zip,String name,String xml)throws IOException{
        zip.putNextEntry(new ZipEntry(name));zip.write(xml.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
    }
    @Test public void docxStyledParagraphTableImageAndExplicitPageBreak()throws Exception{
        Context c=context();
        File word=File.createTempFile("paperflow-word-fixture-",".docx",c.getCacheDir()),
             out=File.createTempFile("paperflow-word-output-",".pdf",c.getCacheDir()),
             picture=png(c,0xff008040,64,48);
        try{
            String ns=" xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
            String xml="<w:document"+ns+
                " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""+
                " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\""+
                " xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\"><w:body>"+
                "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:b/><w:sz w:val=\"40\"/><w:color w:val=\"1844AC\"/></w:rPr><w:t>PaperFlow 中文用立</w:t></w:r></w:p>"+
                "<w:tbl><w:tblGrid><w:gridCol w:w=\"4000\"/><w:gridCol w:w=\"4000\"/></w:tblGrid>"+
                "<w:tr><w:tc><w:p><w:r><w:t>Table A</w:t></w:r></w:p></w:tc>"+
                "<w:tc><w:p><w:r><w:t>Table B</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"+
                "<w:p><w:r><w:drawing><wp:inline><wp:extent cx=\"1270000\" cy=\"952500\"/><a:blip r:embed=\"rIdImage\"/></wp:inline></w:drawing></w:r></w:p>"+
                "<w:p><w:r><w:br w:type=\"page\"/><w:t>Second page</w:t></w:r></w:p>"+
                "<w:sectPr><w:pgSz w:w=\"12240\" w:h=\"15840\"/><w:pgMar w:left=\"1080\" w:right=\"1080\" w:top=\"1080\" w:bottom=\"1080\"/></w:sectPr>"+
                "</w:body></w:document>";
            try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(word))){
                zipPart(zip,"word/document.xml",xml);
                zipPart(zip,"word/_rels/document.xml.rels",
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"+
                    "<Relationship Id=\"rIdImage\" Target=\"media/image.png\"/></Relationships>");
                zip.putNextEntry(new ZipEntry("word/media/image.png"));
                try(InputStream in=new FileInputStream(picture)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)zip.write(b,0,n);}
                zip.closeEntry();
            }
            DocxPdfConverter.Result result=DocxPdfConverter.convert(word,out);assertEquals(2,result.pages);
            try(PDDocument doc=PDDocument.load(out)){
                assertEquals(2,doc.getNumberOfPages());
                assertEquals(612f,doc.getPage(0).getMediaBox().getWidth(),1f);
                assertEquals(792f,doc.getPage(0).getMediaBox().getHeight(),1f);
            }
            try(PdfEditor editor=new PdfEditor(c);InputStream in=new FileInputStream(out)){
                editor.open(in);assertEquals(2,editor.count());
                for(int i=0;i<2;i++){
                    PdfEditor.Rendered r=editor.render(i,false);
                    try{
                        boolean ink=false,green=false;
                        for(int y=0;y<r.bitmap.getHeight();y+=3)for(int x=0;x<r.bitmap.getWidth();x+=3){
                            int pixel=r.bitmap.getPixel(x,y);
                            if(Color.red(pixel)<180||Color.green(pixel)<180||Color.blue(pixel)<180)ink=true;
                            if(Color.green(pixel)>85&&Color.red(pixel)<60&&Color.blue(pixel)<120)green=true;
                        }
                        assertTrue("page "+i+" contains visible content",ink);
                        if(i==0)assertTrue("first page contains the inline image",green);
                    }finally{r.recycle();}
                }
            }
        }finally{word.delete();out.delete();picture.delete();}
    }
}
