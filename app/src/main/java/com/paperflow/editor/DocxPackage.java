package com.paperflow.editor;

import java.io.*;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.DocumentBuilder;
import org.w3c.dom.*;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/** Reads only internal DOCX parts. External relationships and DTDs are never followed. */
final class DocxPackage implements Closeable {
    static final int MAX_FILE=64*1024*1024,MAX_XML=8*1024*1024,MAX_MEDIA=24*1024*1024;
    private final ZipFile zip;
    private long expanded;
    DocxPackage(File file)throws IOException{
        if(file.length()>MAX_FILE)throw new IOException("Word 文件超过 64 MB");
        zip=new ZipFile(file);
        if(zip.size()>10000||zip.getEntry("word/document.xml")==null){
            zip.close();throw new IOException("不是可读取的 DOCX 文档（旧版 .doc 请先另存为 .docx）");
        }
    }
    static void copy(InputStream in,File file)throws IOException{copy(in,file,null);}
    static void copy(InputStream in,File file,ConversionSession session)throws IOException{
        ConversionSession.check(session);
        try(OutputStream out=new FileOutputStream(file)){
            byte[] buf=new byte[65536];long total=0;int n;
            while((n=in.read(buf))!=-1){
                ConversionSession.check(session);
                total+=n;if(total>MAX_FILE)throw new IOException("Word 文件超过 64 MB");
                out.write(buf,0,n);
            }
        }
    }
    boolean has(String path){return path!=null&&zip.getEntry(path)!=null;}
    byte[] bytes(String path,int limit)throws IOException{
        ZipEntry entry=path==null?null:zip.getEntry(path);
        if(entry==null||entry.isDirectory())throw new IOException("DOCX 缺少内部文件："+path);
        if(entry.getSize()>limit)throw new IOException("DOCX 内部文件超过大小限制："+path);
        try(InputStream in=zip.getInputStream(entry);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[32768];int n,total=0;
            while((n=in.read(buf))!=-1){
                total+=n;expanded+=n;
                if(total>limit||expanded>256L*1024*1024)throw new IOException("DOCX 解压数据超过安全限制");
                out.write(buf,0,n);
            }
            return out.toByteArray();
        }
    }
    Document xml(String path)throws IOException{
        if(!has(path))return null;
        return parse(bytes(path,MAX_XML));
    }
    static Document parse(byte[] bytes)throws IOException{
        try{
            Charset charset=StandardCharsets.UTF_8;
            int offset=0;
            if(bytes.length>=2){
                int a=bytes[0]&255,b=bytes[1]&255;
                if(a==255&&b==254){charset=StandardCharsets.UTF_16LE;offset=2;}
                else if(a==254&&b==255){charset=StandardCharsets.UTF_16BE;offset=2;}
                else if(a==0&&b==60)charset=StandardCharsets.UTF_16BE;
                else if(a==60&&b==0)charset=StandardCharsets.UTF_16LE;
            }
            if(bytes.length>=3&&(bytes[0]&255)==239&&(bytes[1]&255)==187&&(bytes[2]&255)==191)offset=3;
            String value=charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes,offset,bytes.length-offset)).toString();
            if(value.contains("<!DOCTYPE")||value.indexOf('\0')>=0)throw new IOException("不允许 DOCX XML 的 DTD 或无效编码");
            DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);
            DocumentBuilder builder=f.newDocumentBuilder();
            builder.setEntityResolver((publicId,systemId)->{throw new SAXException("External entity prohibited");});
            return builder.parse(new InputSource(new StringReader(value)));
        }catch(IOException e){throw e;}
        catch(StackOverflowError e){throw new IOException("Word XML 嵌套过深",e);}
        catch(Exception e){throw new IOException("无法解析 Word 文档 XML",e);}
    }
    static String local(Node n){return n.getLocalName()!=null?n.getLocalName():n.getNodeName().replaceFirst("^.*:","");}
    static boolean is(Node n,String name){return n!=null&&n.getNodeType()==Node.ELEMENT_NODE&&name.equals(local(n));}
    static List<Element> children(Node n){
        List<Element> result=new ArrayList<>();
        if(n!=null)for(Node c=n.getFirstChild();c!=null;c=c.getNextSibling())if(c instanceof Element)result.add((Element)c);
        return result;
    }
    static Element child(Node n,String name){
        if(n!=null)for(Node c=n.getFirstChild();c!=null;c=c.getNextSibling())if(is(c,name))return (Element)c;
        return null;
    }
    static Element first(Node n,String name){
        if(n instanceof Element&&is(n,name))return (Element)n;
        if(n instanceof Element||n instanceof Document){
            NodeList list=((n instanceof Document)?((Document)n).getElementsByTagNameNS("*",name):
                ((Element)n).getElementsByTagNameNS("*",name));
            if(list.getLength()>0)return (Element)list.item(0);
        }
        return null;
    }
    static String attr(Element e,String name){
        if(e==null)return "";
        NamedNodeMap a=e.getAttributes();
        for(int i=0;i<a.getLength();i++){Node v=a.item(i);if(local(v).equals(name))return v.getNodeValue();}
        return "";
    }
    static String val(Element e){return attr(e,"val");}
    static int number(String s,int fallback){try{return Integer.parseInt(s);}catch(Exception e){return fallback;}}
    static float twips(String s,float fallback){try{return Integer.parseInt(s)/20f;}catch(Exception e){return fallback;}}
    static boolean on(Element e){return e!=null&&!Arrays.asList("0","false","off","none").contains(val(e));}
    // Resolve only a relative path inside the word/ package. Never follow external URLs.
    static String internalTarget(String source,String target){
        if(target==null||target.isEmpty()||target.contains(":")||target.contains("\\")||target.contains("?")||target.contains("#"))return null;
        String raw=target.startsWith("/")?target.substring(1):source.substring(0,source.lastIndexOf('/')+1)+target;
        Deque<String> parts=new ArrayDeque<>();
        for(String p:raw.split("/")){
            if(p.isEmpty()||p.equals("."))continue;
            if(p.equals("..")){if(parts.isEmpty())return null;parts.removeLast();}
            else parts.addLast(p);
        }
        String path=String.join("/",parts);
        return path.startsWith("word/")?path:null;
    }
    Map<String,String> relationships(String source)throws IOException{
        int slash=source.lastIndexOf('/');
        String path=source.substring(0,slash+1)+"_rels/"+source.substring(slash+1)+".rels";
        Document doc=xml(path);Map<String,String> map=new HashMap<>();
        if(doc!=null)for(Element e:children(doc.getDocumentElement())){
            if(!is(e,"Relationship")||"External".equalsIgnoreCase(attr(e,"TargetMode")))continue;
            String resolved=internalTarget(source,attr(e,"Target"));
            if(resolved!=null)map.put(attr(e,"Id"),resolved);
        }
        return map;
    }
    @Override public void close()throws IOException{zip.close();}
}
