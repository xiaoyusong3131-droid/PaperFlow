package com.paperflow.editor;
import org.junit.Test;
import static org.junit.Assert.assertTrue;
public class ImageTransformTest {
    @Test public void rotatedCornerResizeMoveAndRotation(){
        assertTrue(ImageTransformChecks.run()>70000);
    }
}
