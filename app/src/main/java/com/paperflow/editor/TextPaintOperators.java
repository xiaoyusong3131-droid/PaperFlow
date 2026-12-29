package com.paperflow.editor;

import com.tom_roush.pdfbox.contentstream.PDFStreamEngine;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.contentstream.operator.color.*;
import com.tom_roush.pdfbox.contentstream.operator.state.*;
import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColorSpace;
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
        engine.addOperator(new SetNonStrokingDeviceCMYKColor());
        engine.addOperator(new SetStrokingDeviceCMYKColor());
        engine.addOperator(new SetNonStrokingColorSpace());
        engine.addOperator(new SetStrokingColorSpace());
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
                if(operands.size()!=1||!(operands.get(0) instanceof COSName)||
                   engine.getResources()==null||
                   engine.getResources().getColorSpace((COSName)operands.get(0))==null)
                    throw invalid(op);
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
