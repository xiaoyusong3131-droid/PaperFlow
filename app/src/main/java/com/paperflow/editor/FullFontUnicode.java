package com.paperflow.editor;

import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.common.PDStream;
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class FullFontUnicode {
    private static String hex(byte[] bytes){
        StringBuilder b=new StringBuilder();
        for(byte v:bytes)b.append(String.format(Locale.ROOT,"%02X",v&255));
        return b.toString();
    }
    static PDType0Font repair(PDDocument doc,PDType0Font font,String text)throws IOException{
        Map<String,String> mappings=new LinkedHashMap<>();
        boolean needsRepair=false;
        for(int i=0;i<text.length();){
            int cp=text.codePointAt(i);i+=Character.charCount(cp);
            if(cp=='\n'||cp=='\r')continue;
            String u=new String(Character.toChars(cp));
            byte[] bytes;
            try{bytes=font.encode(u);}catch(IOException|RuntimeException ex){
                throw new IOException("下载字体确实无法编码「"+u+"」，请尝试其他完整字体。",ex);
            }
            if(bytes.length!=2)throw new IOException("完整字体编码不是预期的双字节 CID");
            int code=((bytes[0]&255)<<8)|(bytes[1]&255);
            if(code==0||(!font.hasGlyph(code)&&cp!=32))
                throw new IOException("下载字体缺少实际字形「"+u+"」");
            String key=hex(bytes),value=hex(u.getBytes(StandardCharsets.UTF_16BE));
            String old=mappings.put(key,value);
            if(old!=null&&!old.equals(value))
                throw new IOException("字体将不同字符映射到同一字形编码，无法安全保留文字内容");
            if(!u.equals(font.toUnicode(code)))needsRepair=true;
        }
        if(!needsRepair)return font;
        COSBase raw=font.getCOSObject().getDictionaryObject(COSName.TO_UNICODE);
        if(!(raw instanceof COSStream))throw new IOException("完整字体没有可修复的 Unicode 映射");
        String cmap;
        try(InputStream in=((COSStream)raw).createInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;
            while((n=in.read(b))!=-1){
                if(out.size()+n>16*1024*1024)throw new IOException("Unicode 映射过大");
                out.write(b,0,n);
            }
            cmap=new String(out.toByteArray(),StandardCharsets.US_ASCII);
        }
        int end=cmap.lastIndexOf("endcmap");
        if(end<0)throw new IOException("Unicode 映射格式异常");
        StringBuilder patch=new StringBuilder("\n");
        List<Map.Entry<String,String>> entries=new ArrayList<>(mappings.entrySet());
        for(int i=0;i<entries.size();i+=100){
            int stop=Math.min(i+100,entries.size());
            patch.append(stop-i).append(" beginbfchar\n");
            for(int j=i;j<stop;j++){
                Map.Entry<String,String> e=entries.get(j);
                patch.append('<').append(e.getKey()).append("> <").append(e.getValue()).append(">\n");
            }
            patch.append("endbfchar\n");
        }
        PDStream stream=new PDStream(doc);
        try(OutputStream out=stream.createOutputStream(COSName.FLATE_DECODE)){
            out.write((cmap.substring(0,end)+patch+cmap.substring(end)).getBytes(StandardCharsets.US_ASCII));
        }
        font.getCOSObject().setItem(COSName.TO_UNICODE,stream.getCOSObject());
        PDType0Font repaired=new PDType0Font(font.getCOSObject());
        for(Map.Entry<String,String> e:mappings.entrySet()){
            int code=Integer.parseInt(e.getKey(),16);
            String actual=repaired.toUnicode(code);
            if(actual==null||!hex(actual.getBytes(StandardCharsets.UTF_16BE)).equals(e.getValue()))
                throw new IOException("Unicode 映射修复后仍不一致，已取消替换");
        }
        return repaired;
    }
}
