package com.paperflow.editor;
import org.junit.Test;
import static org.junit.Assert.assertTrue;
public class TextBlockLayoutTest {
    @Test public void multilineAndDragBounds(){assertTrue(TextBlockLayoutChecks.run()>32000);}
}
