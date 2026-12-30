package com.paperflow.editor;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MainActivityStartupTest {
    @Test public void activityOpensEditorHomeScreen() {
        Intent intent = new Intent(
            InstrumentationRegistry.getInstrumentation().getTargetContext(),
            MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity activity = InstrumentationRegistry.getInstrumentation().startActivitySync(intent);
        try {
            assertNotNull(activity);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertTrue("PaperFlow home screen did not appear; inspect startup error details",
                containsText(activity.getWindow().getDecorView(), "让每一页，都可编辑"));
            assertTrue(containsText(activity.getWindow().getDecorView(), "Word 转 PDF"));
            assertTrue(containsText(activity.getWindow().getDecorView(), "图片转 PDF"));
            assertTrue(containsText(activity.getWindow().getDecorView(), "选择 PDF 文件  ›"));
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
                for(String label:new String[]{"选择 PDF 文件  ›","选择 Word","选择图片"}){
                    View control=findText(activity.getWindow().getDecorView(),label);
                    assertNotNull("Missing home control: "+label,control);
                    assertTrue("Home control is not clickable: "+label,control.isClickable()&&control.isEnabled());
                    float density=activity.getResources().getDisplayMetrics().density;
                    assertTrue("Home control has no touch target: "+label,
                        control.getMeasuredWidth()>=Math.round(44*density)&&control.getMeasuredHeight()>=Math.round(44*density));
                }
            });
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(activity::finish);
        }
    }

    private static View findText(View view,String expected){
        if(!view.isShown())return null;
        if(view instanceof TextView&&expected.contentEquals(((TextView)view).getText()))return view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                View result=findText(group.getChildAt(i),expected);
                if(result!=null)return result;
            }
        }
        return null;
    }
    private static boolean containsText(View view, String expected) {
        if (!view.isShown()) return false;
        if (view instanceof TextView
            && expected.contentEquals(((TextView) view).getText())) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsText(group.getChildAt(i), expected)) return true;
            }
        }
        return false;
    }
}
