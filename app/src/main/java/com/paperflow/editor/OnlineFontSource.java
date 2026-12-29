package com.paperflow.editor;

import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

final class OnlineFontSource {
    static final int LIMIT=64*1024*1024;
    static final String ALIBABA="https://www.alibabafonts.com/";
    static final String NOTO="https://fonts.google.com/noto/specimen/Noto+Sans+SC";
    // Static upstream-derived OFL font, published in the NanGuo-Fonts source repository.
    static final String BASE="https://raw.githubusercontent.com/catusf/NanGuo-Fonts/main/sources/Heiti/base-font/";
    static boolean supports(String name){
        String n=name.toLowerCase(Locale.ROOT);
        return n.contains("alibaba")||n.contains("puhui")||n.contains("notosanssc")||n.contains("sourcehansans");
    }
    static String weight(String name){
        String n=name.toLowerCase(Locale.ROOT);
        if(n.contains("bold"))return null;
        if(n.contains("light")||n.contains("medium")||n.contains("black")||n.contains("thin")||n.contains("italic")||n.contains("semi")||n.contains("extra"))return null;
        return "Regular";
    }
    interface Progress {void update(int percent);}
    static final class Download {
        volatile boolean cancelled;
        volatile HttpsURLConnection connection;
        void cancel(){cancelled=true; HttpsURLConnection c=connection;if(c!=null)c.disconnect();}
        void check()throws IOException{if(cancelled)throw new IOException("下载已取消");}
        byte[] fetch(File cache,String weight,Progress progress)throws IOException{
            if(!"Regular".equals(weight)&&!"Bold".equals(weight))throw new IOException("暂无该字重的推荐下载");
            File target=new File(cache,"NotoSansSC-"+weight+".ttf");
            check();
            if(target.isFile()&&target.length()<=LIMIT){
                byte[] bytes=Files.readAllBytes(target.toPath());
                if(staticTtf(bytes)){progress.update(100);return bytes;}
                target.delete();
            }
            URL url=new URL(BASE+target.getName());
            HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
            connection=c;
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);c.setReadTimeout(15000);
            c.setRequestProperty("Accept","application/octet-stream");
            try{
                check();
                if(c.getResponseCode()!=200)throw new IOException("字体服务器返回 "+c.getResponseCode()+"，请尝试官网或本地导入");
                long length=c.getContentLengthLong();
                if(length>LIMIT)throw new IOException("字体超过 64 MB");
                try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buf=new byte[32768];int n,total=0;
                    while((n=in.read(buf))!=-1){
                        check();total+=n;if(total>LIMIT)throw new IOException("字体超过 64 MB");
                        out.write(buf,0,n);
                        if(length>0)progress.update((int)Math.min(99,total*100L/length));
                    }
                    check();byte[] bytes=out.toByteArray();
                    if(!staticTtf(bytes))throw new IOException("下载内容不是兼容的静态 TTF");
                    return bytes;
                }
            }finally{connection=null;c.disconnect();}
        }
    }
    static boolean staticTtf(byte[] b){
        if(b.length<1024||b[0]!=0||b[1]!=1||b[2]!=0||b[3]!=0)return false;
        int count=((b[4]&255)<<8)|(b[5]&255);
        if(12L+16L*count>b.length)return false;
        boolean glyf=false;
        for(int i=0;i<count;i++){
            int p=12+16*i;
            String tag=new String(b,p,4,java.nio.charset.StandardCharsets.US_ASCII);
            if(tag.equals("fvar"))return false;
            if(tag.equals("glyf"))glyf=true;
        }
        return glyf;
    }
    static void save(File cache,String weight,byte[] bytes)throws IOException{
        if(!cache.isDirectory()&&!cache.mkdirs())throw new IOException("无法创建字体缓存");
        File tmp=File.createTempFile("font-",".tmp",cache);
        try{
            Files.write(tmp.toPath(),bytes);
            Files.move(tmp.toPath(),new File(cache,"NotoSansSC-"+weight+".ttf").toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }finally{tmp.delete();}
    }
}
