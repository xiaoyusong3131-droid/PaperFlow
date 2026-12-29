package com.paperflow.editor;

import android.graphics.Bitmap;
import com.tom_roush.pdfbox.cos.COSBase;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColorSpace;
import java.io.IOException;

/**
 * Minimal DeviceCMYK implementation for the PdfBox-Android 2.0.27.0 port.
 *
 * That fork has no PDDeviceCMYK class and its PDColorSpace.create() explicitly
 * falls back from /DeviceCMYK to DeviceRGB. This class is used only by
 * PaperFlow's text-state parser to retain the four source components. PDF
 * output is written with native k/K operators, so the document does not depend
 * on a private application color-space resource.
 */
final class PaperFlowDeviceCMYK extends PDColorSpace {
    static final PaperFlowDeviceCMYK INSTANCE = new PaperFlowDeviceCMYK();
    private static final float[] DEFAULT_DECODE = {0,1,0,1,0,1,0,1};
    private final PDColor initial = new PDColor(new float[]{0,0,0,1}, this);

    private PaperFlowDeviceCMYK() {}

    @Override public String getName() {
        return COSName.DEVICECMYK.getName();
    }

    @Override public int getNumberOfComponents() {
        return 4;
    }

    @Override public float[] getDefaultDecode(int bitsPerComponent) {
        return DEFAULT_DECODE.clone();
    }

    @Override public PDColor getInitialColor() {
        return initial;
    }

    /** Simple device-independent preview conversion; the PDF keeps CMYK values. */
    @Override public float[] toRGB(float[] value) throws IOException {
        if (value == null || value.length != 4) {
            throw new IOException("DeviceCMYK 必须包含 C、M、Y、K 四个分量");
        }
        float c = clamp(value[0]);
        float m = clamp(value[1]);
        float y = clamp(value[2]);
        float k = clamp(value[3]);
        return new float[]{
            (1f-c)*(1f-k),
            (1f-m)*(1f-k),
            (1f-y)*(1f-k)
        };
    }

    /**
     * This compatibility object is intentionally not registered for PDF image
     * decoding. PdfBox-Android's image pipeline has no CMYK raster decoder.
     * Failing explicitly is safer than silently returning incorrectly colored
     * pixels if it is accidentally used for an image.
     */
    @Override public Bitmap toRGBImage(Bitmap raster) throws IOException {
        throw new IOException("当前兼容层仅用于保留文字的 CMYK 色值，不支持 CMYK 位图解码");
    }

    @Override public COSBase getCOSObject() {
        return COSName.DEVICECMYK;
    }

    private static float clamp(float value) {
        if (!Float.isFinite(value)) return 0;
        return Math.max(0f, Math.min(1f, value));
    }
}
