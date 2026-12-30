package com.paperflow.editor;

import android.content.ContentResolver;
import android.graphics.*;
import android.media.ExifInterface;
import android.net.Uri;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.graphics.image.*;
import java.io.*;
import java.util.*;

/** One bitmap at a time; PDFBox scratch streams use disk beyond the memory budget. */
final class ImagePdfConverter {
    static final int MAX_IMAGES=200;
    static final class Item {
        final Uri uri;final int rotation;
        Item(Uri u,int r){uri=u;rotation=((r%360)+360)%360;}
    }
    static final class Options {
        final int paper,direction,quality;
        final float margin;
        Options(int p,int d,int q,float m){
            if(q<0||q>2)throw new IllegalArgumentException("无效质量");
            paper=p;direction=d;quality=q;margin=m;
        }
    }
    interface Input {InputStream open()throws IOException;}
    interface Progress {void report(int finished,int total);}
    private static InputStream checked(Input source)throws IOException{
        InputStream in=source.open();
        if(in==null)throw new IOException("无法读取图片");
        return in;
    }
    static Bitmap decode(Input source,int maxSide,long maxPixels,int userRotation)throws IOException{
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        try(InputStream in=checked(source)){BitmapFactory.decodeStream(in,null,bounds);}
        if(bounds.outWidth<=0||bounds.outHeight<=0)throw new IOException("不支持此图片格式或文件已损坏");
        BitmapFactory.Options opt=new BitmapFactory.Options();
        opt.inSampleSize=ConversionGeometry.sampleSize(bounds.outWidth,bounds.outHeight,maxSide,maxPixels);
        opt.inPreferredConfig=Bitmap.Config.ARGB_8888;
        Bitmap image;
        try(InputStream in=checked(source)){image=BitmapFactory.decodeStream(in,null,opt);}
        if(image==null)throw new IOException("图片解码失败");
        try{
            int orientation=ExifInterface.ORIENTATION_NORMAL;
            try(InputStream in=checked(source)){
                orientation=new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);
            }catch(IOException|RuntimeException ignored){}
            Matrix matrix=new Matrix();
            switch(orientation){
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:matrix.setScale(-1,1);break;
                case ExifInterface.ORIENTATION_ROTATE_180:matrix.setRotate(180);break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL:matrix.setScale(1,-1);break;
                case ExifInterface.ORIENTATION_TRANSPOSE:matrix.setRotate(90);matrix.postScale(-1,1);break;
                case ExifInterface.ORIENTATION_ROTATE_90:matrix.setRotate(90);break;
                case ExifInterface.ORIENTATION_TRANSVERSE:matrix.setRotate(-90);matrix.postScale(-1,1);break;
                case ExifInterface.ORIENTATION_ROTATE_270:matrix.setRotate(-90);break;
            }
            matrix.postRotate(userRotation);
            if(!matrix.isIdentity()){
                Bitmap rotated=Bitmap.createBitmap(image,0,0,image.getWidth(),image.getHeight(),matrix,true);
                if(rotated!=image){image.recycle();image=rotated;}
            }
            return image;
        }catch(RuntimeException|OutOfMemoryError e){image.recycle();throw e;}
    }
    static void convert(ContentResolver resolver,List<Item> items,Options options,
                        File output,File scratch,Progress progress)throws IOException{
        convert(resolver,items,options,output,scratch,progress,null);
    }
    static void convert(ContentResolver resolver,List<Item> items,Options options,
                        File output,File scratch,Progress progress,ConversionSession session)throws IOException{
        ConversionSession.check(session);
        if(items.isEmpty()||items.size()>MAX_IMAGES)throw new IOException("请选择 1–"+MAX_IMAGES+" 张图片");
        try(PDDocument doc=new PDDocument(MemoryUsageSetting.setupMixed(16L*1024*1024).setTempDir(scratch))){
            for(int index=0;index<items.size();index++){
                ConversionSession.check(session);
                Item item=items.get(index);
                int side=options.quality==0?1600:options.quality==1?2600:4096;
                long requested=options.quality==0?2000000L:options.quality==1?5000000L:8000000L;
                // LosslessFactory and color/rotation intermediates can consume several copies of a bitmap.
                // Adapt to the device's heap limit rather than assuming all Android phones have the same RAM.
                long pixels=Math.min(requested,Math.max(750000L,Runtime.getRuntime().maxMemory()/64L));
                Bitmap b=null;
                try{
                    b=decode(()->resolver.openInputStream(item.uri),side,pixels,item.rotation);
                    ConversionGeometry.Page fit=ConversionGeometry.imagePage(b.getWidth(),b.getHeight(),
                        options.paper,options.direction,options.margin);
                    PDPage page=new PDPage(new PDRectangle(fit.width,fit.height));doc.addPage(page);
                    PDImageXObject image;
                    ConversionSession.check(session);
                    if(options.quality==2){
                        image=LosslessFactory.createFromImage(doc,b);
                    }else{
                        // Use white paper beneath transparency rather than an accidental black background.
                        if(b.hasAlpha()){
                            Bitmap flat=Bitmap.createBitmap(b.getWidth(),b.getHeight(),Bitmap.Config.ARGB_8888);
                            Canvas c=new Canvas(flat);c.drawColor(Color.WHITE);
                            c.drawBitmap(b,0,0,new Paint(Paint.FILTER_BITMAP_FLAG));
                            flat.setHasAlpha(false);b.recycle();b=flat;
                        }
                        image=JPEGFactory.createFromImage(doc,b,options.quality==0?.70f:.92f);
                    }
                    try(PDPageContentStream cs=new PDPageContentStream(doc,page)){
                        cs.drawImage(image,fit.x,fit.y,fit.imageWidth,fit.imageHeight);
                    }
                }catch(InterruptedIOException e){throw e;
                }catch(IOException|RuntimeException e){
                    throw new IOException("第 "+(index+1)+" 张图片转换失败："+e.getMessage(),e);
                }finally{if(b!=null)b.recycle();}
                ConversionSession.check(session);
                if(progress!=null)progress.report(index+1,items.size());
            }
            ConversionSession.check(session);doc.save(output);ConversionSession.check(session);
        }
    }
}
