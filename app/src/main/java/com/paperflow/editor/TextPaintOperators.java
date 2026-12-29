package com.paperflow.editor;

import com.tom_roush.pdfbox.contentstream.PDFStreamEngine;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.contentstream.operator.OperatorProcessor;
import com.tom_roush.pdfbox.contentstream.operator.color.*;
import com.tom_roush.pdfbox.contentstream.operator.state.*;
import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColorSpace;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceCMYK;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import java.io.IOException;
import java.util.List;

/**
 * PDFTextStripper's LegacyPDFStreamEngine registers text operators, but NOT
 * the color and stroke operators. Register the same paint operators used by
 * PDFGraphicsStreamEngine before reading any text. q/Q and gs are already
 * registered by LegacyPDFStreamEngine and must retain their original behavior.
 */
final class TextPaintOperators {
    private TextPaintOperators(){}
    static void install(PDFStreamEngine engine){
        engine.addOperator(new SetNonStrokingDeviceGrayColor());
        engine.addOperator(new SetStrokingDeviceGrayColor());
        engine.addOperator(new SetNonStrokingDeviceRGBColor());
        engine.addOperator(new SetStrokingDeviceRGBColor());
        // Register the library handlers first, then override k/K and cs/CS
        // with explicit built-in device-space handling. In PdfBox-Android
        // 2.0.27.0, relying on generic resource resolution for DeviceCMYK can
        // leave PDFTextStripper with an RGB state even when the stream says k.
        engine.addOperator(new SetNonStrokingDeviceCMYKColor());
        engine.addOperator(new SetStrokingDeviceCMYKColor());
        engine.addOperator(new SetNonStrokingColorSpace());
        engine.addOperator(new SetStrokingColorSpace());
        engine.addOperator(new ExactDeviceCmyk(false));
        engine.addOperator(new ExactDeviceCmyk(true));
        engine.addOperator(new ExactDeviceColorSpace(false));
        engine.addOperator(new ExactDeviceColorSpace(true));
        engine.addOperator(new SetNonStrokingColor());
        engine.addOperator(new SetStrokingColor());
        engine.addOperator(new SetNonStrokingColorN());
        engine.addOperator(new SetStrokingColorN());
        engine.addOperator(new SetLineWidth());
        engine.addOperator(new SetLineCapStyle());
        engine.addOperator(new SetLineJoinStyle());
        engine.addOperator(new SetLineMiterLimit());
        engine.addOperator(new SetLineDashPattern());
        engine.addOperator(new SetRenderingIntent());
    }
    private static final class ExactDeviceCmyk extends OperatorProcessor {
        private final boolean stroking;
        ExactDeviceCmyk(boolean stroking){this.stroking=stroking;}
        @Override public String getName(){return stroking?"K":"k";}
        @Override public void process(Operator operator,List<COSBase> operands)throws IOException{
            numbers(getName(),operands,4);
            float[] components=new float[4];
            for(int i=0;i<4;i++){
                components[i]=((COSNumber)operands.get(i)).floatValue();
                if(components[i]<0||components[i]>1)throw invalid(getName());
            }
            PDColor color=new PDColor(components,PDDeviceCMYK.INSTANCE);
            if(stroking){
                getContext().getGraphicsState().setStrokingColorSpace(PDDeviceCMYK.INSTANCE);
                getContext().getGraphicsState().setStrokingColor(color);
            }else{
                getContext().getGraphicsState().setNonStrokingColorSpace(PDDeviceCMYK.INSTANCE);
                getContext().getGraphicsState().setNonStrokingColor(color);
            }
        }
    }
    private static final class ExactDeviceColorSpace extends OperatorProcessor {
        private final boolean stroking;
        ExactDeviceColorSpace(boolean stroking){this.stroking=stroking;}
        @Override public String getName(){return stroking?"CS":"cs";}
        @Override public void process(Operator operator,List<COSBase> operands)throws IOException{
            if(operands.size()!=1||!(operands.get(0) instanceof COSName))throw invalid(getName());
            COSName name=(COSName)operands.get(0);
            PDColorSpace colorSpace;
            if(COSName.DEVICEGRAY.equals(name))colorSpace=PDDeviceGray.INSTANCE;
            else if(COSName.DEVICERGB.equals(name))colorSpace=PDDeviceRGB.INSTANCE;
            else if(COSName.DEVICECMYK.equals(name))colorSpace=PDDeviceCMYK.INSTANCE;
            else{
                if(getContext().getResources()==null)throw invalid(getName());
                colorSpace=getContext().getResources().getColorSpace(name);
                if(colorSpace==null)throw invalid(getName());
            }
            if(stroking){
                getContext().getGraphicsState().setStrokingColorSpace(colorSpace);
                getContext().getGraphicsState().setStrokingColor(colorSpace.getInitialColor());
            }else{
                getContext().getGraphicsState().setNonStrokingColorSpace(colorSpace);
                getContext().getGraphicsState().setNonStrokingColor(colorSpace.getInitialColor());
            }
        }
    }
    static boolean critical(String op){
        switch(op){
            case "g":case "G":case "rg":case "RG":case "k":case "K":
            case "cs":case "CS":case "sc":case "SC":case "scn":case "SCN":
            case "gs":case "q":case "Q":case "ri":
            case "w":case "J":case "j":case "M":case "d":case "Tr":
                return true;
            default:return false;
        }
    }
    private static IOException invalid(String op){
        return new IOException("原文颜色或绘制状态无法安全读取（"+op+"），未使用默认颜色替换");
    }
    private static void numbers(String op,List<COSBase> operands,int count)throws IOException{
        if(operands.size()!=count)throw invalid(op);
        for(COSBase value:operands)
            if(!(value instanceof COSNumber)||!Float.isFinite(((COSNumber)value).floatValue()))
                throw invalid(op);
    }
    // Some PDFBox processors ignore malformed operands rather than throw.
    // Do not allow that to leave a stale/default color in an editable run.
    static void validate(PDFStreamEngine engine,Operator operator,List<COSBase> operands)throws IOException{
        String op=operator.getName();
        switch(op){
            case "g":case "G":numbers(op,operands,1);break;
            case "rg":case "RG":numbers(op,operands,3);break;
            case "k":case "K":numbers(op,operands,4);break;
            case "cs":case "CS":
                if(operands.size()!=1||!(operands.get(0) instanceof COSName))
                    throw invalid(op);
                COSName colorName=(COSName)operands.get(0);
                boolean device=COSName.DEVICEGRAY.equals(colorName)||
                    COSName.DEVICERGB.equals(colorName)||COSName.DEVICECMYK.equals(colorName);
                if(!device&&(engine.getResources()==null||
                    engine.getResources().getColorSpace(colorName)==null))throw invalid(op);
                break;
            case "sc":case "SC":case "scn":case "SCN":
                PDColorSpace space=Character.isUpperCase(op.charAt(0))?
                    engine.getGraphicsState().getStrokingColorSpace():
                    engine.getGraphicsState().getNonStrokingColorSpace();
                if(space==null)throw invalid(op);
                // Patterns may be used for unrelated graphics. The style
                // capture rejects patterned text instead of approximating it.
                if(!"Pattern".equals(space.getName()))
                    numbers(op,operands,space.getNumberOfComponents());
                break;
            case "gs":
                if(operands.size()!=1||!(operands.get(0) instanceof COSName)||
                   engine.getResources()==null||
                   engine.getResources().getExtGState((COSName)operands.get(0))==null)
                    throw invalid(op);
                break;
            case "ri":
                if(operands.size()!=1||!(operands.get(0) instanceof COSName))throw invalid(op);
                String intent=((COSName)operands.get(0)).getName();
                if(!"AbsoluteColorimetric".equals(intent)&&!"RelativeColorimetric".equals(intent)&&
                   !"Saturation".equals(intent)&&!"Perceptual".equals(intent))throw invalid(op);
                break;
            case "Q":
                if(engine.getGraphicsStackSize()<=1)throw invalid(op);
                break;
            default:break;
        }
    }
}
