package com.paperflow.editor;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import org.w3c.dom.Document;

public final class ConversionChecks {
    private static int checks;
    private static void check(boolean value,String message){
        checks++;if(!value)throw new AssertionError(message);
    }
    private static void geometry(){
        for(int w:new int[]{1,100,1200,4096})for(int h:new int[]{1,80,1600,4096})
            for(int paper=0;paper<4;paper++)for(int direction=0;direction<3;direction++)
                for(float margin:new float[]{0,12,30}){
                    ConversionGeometry.Page p=ConversionGeometry.imagePage(w,h,paper,direction,margin);
                    check(p.width>0&&p.height>0&&p.imageWidth>0&&p.imageHeight>0,"positive dimensions");
                    check(p.x>=-.001f&&p.y>=-.001f&&p.x+p.imageWidth<=p.width+.01f&&
                          p.y+p.imageHeight<=p.height+.01f,"image stays within page");
                    check(Math.abs(p.imageWidth/p.imageHeight-w/(float)h)<Math.max(.001f,w/(float)h*.0001f),"no image distortion");
                    check(Math.abs(p.x*2+p.imageWidth-p.width)<.01f&&Math.abs(p.y*2+p.imageHeight-p.height)<.01f,"centered");
                    if(direction==1)check(p.width<=p.height,"portrait");
                    if(direction==2)check(p.width>=p.height,"landscape");
                }
        for(int w:new int[]{1,128,1600,4096,65535,Integer.MAX_VALUE})
            for(int h:new int[]{1,256,2400,40000}){
                int sample=ConversionGeometry.sampleSize(w,h,2600,5000000L);
                long sw=(w+(long)sample-1)/sample,sh=(h+(long)sample-1)/sample;
                check(sw<=2600&&sh<=2600&&sw*sh<=5000000L,"bounded decode");
                check((sample&(sample-1))==0,"power-of-two sample");
            }
    }
    private static void docx()throws Exception{
        String xml="<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p><w:r><w:t>中文用立 test</w:t></w:r></w:p></w:body></w:document>";
        Document d=DocxPackage.parse(xml.getBytes(StandardCharsets.UTF_8));
        check("中文用立 test".equals(DocxPackage.first(d,"t").getTextContent()),"UTF-8 CJK retained");
        d=DocxPackage.parse(xml.replace("UTF-8","UTF-16").getBytes(StandardCharsets.UTF_16));
        check("中文用立 test".equals(DocxPackage.first(d,"t").getTextContent()),"UTF-16 retained");
        for(String encoding:new String[]{"UTF-8","UTF-16LE","UTF-16BE"}){
            String bad="<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY a SYSTEM \"file:///etc/passwd\">]><x>&a;</x>";
            try{DocxPackage.parse(bad.getBytes(java.nio.charset.Charset.forName(encoding)));throw new AssertionError("DTD accepted");}
            catch(IOException expected){checks++;}
        }
        check("word/media/p.png".equals(DocxPackage.internalTarget("word/document.xml","media/p.png")),"relative media");
        check("word/media/p.png".equals(DocxPackage.internalTarget("word/parts/doc.xml","../media/p.png")),"normalize internal target");
        for(String target:new String[]{"../../etc/passwd","https://example.com/x","file:/x","/outside/file","..\\x"}){
            check(DocxPackage.internalTarget("word/document.xml",target)==null,"unsafe target rejected");
        }
        File temp=File.createTempFile("paperflow-docx-test",".docx");
        try{
            try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(temp))){
                zip.putNextEntry(new ZipEntry("word/document.xml"));zip.write(xml.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
                zip.putNextEntry(new ZipEntry("word/_rels/document.xml.rels"));
                zip.write(("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"+
                    "<Relationship Id=\"r1\" Target=\"media/p.png\"/>"+
                    "<Relationship Id=\"r2\" Target=\"https://example.com\" TargetMode=\"External\"/>"+
                    "</Relationships>").getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            }
            try(DocxPackage p=new DocxPackage(temp)){
                check(p.has("word/document.xml"),"valid package");
                check("word/media/p.png".equals(p.relationships("word/document.xml").get("r1")),"relationship resolved");
                check(!p.relationships("word/document.xml").containsKey("r2"),"external relationship ignored");
                try{p.bytes("word/document.xml",10);throw new AssertionError("oversized part accepted");}
                catch(IOException expected){checks++;}
            }
        }finally{temp.delete();}
    }
    private static void cancellation()throws Exception{
        ConversionSession a=new ConversionSession();a.check();
        check(!a.isCancelled(),"new conversion is active");
        check(a.cancel(),"cancel before commit");
        check(a.isCancelled(),"cancel state retained");
        try{a.check();throw new AssertionError("cancelled check succeeded");}
        catch(InterruptedIOException expected){checks++;}
        try{a.beginCommit();throw new AssertionError("cancelled commit succeeded");}
        catch(InterruptedIOException expected){checks++;}
        ConversionSession b=new ConversionSession();b.beginCommit();
        check(!b.cancel(),"commit cannot be cancelled");
        b.check();check(!b.isCancelled(),"committed result not falsely cancelled");
        // The cancellation and commit transitions must never both succeed.
        for(int i=0;i<40;i++){
            ConversionSession c=new ConversionSession();
            java.util.concurrent.CountDownLatch start=new java.util.concurrent.CountDownLatch(1);
            boolean[] values=new boolean[2];
            Thread cancel=new Thread(()->{try{start.await();values[0]=c.cancel();}catch(InterruptedException e){Thread.currentThread().interrupt();}});
            Thread commit=new Thread(()->{try{start.await();c.beginCommit();values[1]=true;}catch(InterruptedIOException expected){}catch(InterruptedException e){Thread.currentThread().interrupt();}});
            cancel.start();commit.start();start.countDown();cancel.join();commit.join();
            check(values[0]!=values[1],"cancel/commit are mutually exclusive");
        }
    }
    private static void layout(){
        for(int w:new int[]{240,280,320,359,360,400,620,760,1000,1440})
            for(int h:new int[]{200,320,439,440,500,720,1000})
                for(float scale:new float[]{1f,1.25f,1.5f,2f}){
                    check(WorkbenchLayout.homeWidth(w)<=w&&WorkbenchLayout.homeWidth(w)<=700,"home width bounded");
                    check(WorkbenchLayout.stackHome(w,scale)==(w<360||scale>1.25f),"narrow or large text stacks cards");
                    check(WorkbenchLayout.imageListHeight(h)>=90&&WorkbenchLayout.imageListHeight(h)<=400,"bounded image list");
                    check(WorkbenchLayout.compactFooterHeight(h)>=68&&WorkbenchLayout.compactFooterHeight(h)<=148,"bounded footer");
                    check(!WorkbenchLayout.wideHeader(w,h)||w>=760&&LayoutMode.sidePanel(w,h),"wide header never squeezes short narrow device");
                    check(!WorkbenchLayout.autoFold(w,h)||h<440&&!LayoutMode.sidePanel(w,h),"only short non-side layouts fold");
                }
    }
    public static void main(String[] args)throws Exception{
        checks=0;geometry();docx();cancellation();layout();
        System.out.println("Conversion, layout, cancellation and safe DOCX checks: "+checks+" passed");
    }
}
