package com.paperflow.editor;
import org.junit.Test;
import static org.junit.Assert.assertTrue;
public class OriginalTextFitTest {
    @Test public void fractionalSizeAndOriginalWidth(){
        assertTrue(OriginalTextFitChecks.run()>12000);
    }
}
