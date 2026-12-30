package com.paperflow.editor;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.*;
import android.widget.*;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity implements PdfCanvas.Listener {
    private static final int BG=0xfff5f7fb, PAPER=0xffffffff, INK=0xff17243a,
        MUTED=0xff64748b, BLUE=0xff2863e8, PALE=0xffe9f0ff, LINE=0xffe2e8f0;
    private static final int OPEN=100,SAVE=101,IMAGE=102,FONT=103,WORD=104,IMAGES_TO_PDF=105;
    private final ExecutorService thumbnailWorker=Executors.newSingleThreadExecutor();
    private ScrollView home;
    private LinearLayout recentRows,homeBody,homeConversion,wordCard,imagesCard;
    private boolean stackedHome,headerHorizontal,tightHeight;
    private ListView imageList;
    private BaseAdapter imageAdapter;
    private TextView imageSettingsSummary,imageSettingsCompact;
    private boolean imagePickerPending;
    private ConversionSession activeConversion;
    private TextView homeCancel,homeLocalBadge,imageHelp;
    private TextView homePdf,homeWord,homeImages,homeResume,homeProgressText,homeClear;
    private ProgressBar homeProgress;
    private boolean homeVisible=true,convertedDocument=false;
    private AlertDialog imageDialog;
    private TextView imageCount;
    private int imagePaper=0,imageDirection=0,imageQuality=1,imageMargin=0;
    private boolean imageConverting=false;
    private final ArrayList<ImageDraft> imageDrafts=new ArrayList<>();
    private static final class ImageDraft {
        final Uri uri;String name;int rotation;Bitmap thumb;boolean queued;
        ImageDraft(Uri u,String n){uri=u;name=n;}
    }
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final RenderGate renderGate=new RenderGate();
    private final EnumMap<PdfCanvas.Tool,TextView> toolButtons=new EnumMap<>(PdfCanvas.Tool.class);
    private PdfEditor editor;
    private PdfCanvas canvas;
    private LinearLayout root,pageChips,toolGrid,header,top,docrow,workspace,controls;
    private ScrollView footerScroll,empty;
    private HorizontalScrollView toolScroll;
    private TextView mark, toggleTools;
    private boolean toolsExpanded=true;
    private LinearLayout toolBody,imageActions;
    private TextView imageEditButton,imageDone,imageDelete;
    private String selectedImageId;
    private int toolColumns=0,lastLayoutW=-1,lastLayoutH=-1;
    private boolean compact=false,sidePanel=false;
    private HorizontalScrollView chipScroll;
    private FrameLayout viewport;
    private TextView filename,subline,save,open,undo,redo,manage,prev,next,jump,status,style;
    private ProgressBar spinner;
    private PdfCanvas.Tool tool=PdfCanvas.Tool.BROWSE;
    private int page=0,count=0,color=0xff26354d;
    private float stroke=2f,textSize=16f;
    private boolean busy=false,dirty=false,editable=false,hasUndo=false,hasRedo=false,destroyed=false;
    private String documentName="未打开文档";
    private Bitmap pendingImage;
    private String recognitionWarning;
    private PendingFontEdit pendingFontEdit;
    private static final class PendingFontEdit{
        final AlertDialog dialog;final EditText input;final PdfEditor.TextRun original;
        final TextView fontButton,errorView;
        PendingFontEdit(AlertDialog d,EditText i,PdfEditor.TextRun r,TextView b,TextView e){
            dialog=d;input=i;original=r;fontButton=b;errorView=e;
        }
    }
    private String startupStage="创建 Activity";
    private interface Done<T>{void accept(T value);}
    private static final class State{
        final int page,count;final boolean edit,undo,redo;
        State(PdfEditor e,int p){page=p;count=e.count();edit=e.editable();undo=e.canUndo();redo=e.canRedo();}
    }

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        try{
            startupStage="初始化 PDF 引擎";
            PDFBoxResourceLoader.init(getApplicationContext());
            editor=new PdfEditor(getApplicationContext());
            startupStage="创建应用界面";
            buildUi();refresh();
        }catch(Exception|LinkageError error){
            android.util.Log.e("PaperFlowStartup","启动失败："+startupStage,error);
            showStartupFailure(error);
        }
    }
    private void showStartupFailure(Throwable error){
        StringWriter trace=new StringWriter();
        error.printStackTrace(new PrintWriter(trace));
        String details="启动阶段："+startupStage+"\n"+
            error.getClass().getName()+": "+String.valueOf(error.getMessage())+"\n\n"+trace;
        LinearLayout screen=new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(22),dp(28),dp(22),dp(20));
        screen.setBackgroundColor(BG);
        TextView title=text("PaperFlow 启动失败",20,INK,true);
        screen.addView(title,lp(-1,dp(42)));
        TextView hint=text("请复制下面的错误信息发给我，我可以据此定位问题。",13,MUTED,false);
        screen.addView(hint,lp(-1,dp(48)));
        ScrollView scroll=new ScrollView(this);
        TextView log=text(details,11,INK,false);
        log.setGravity(Gravity.TOP|Gravity.START);
        log.setTextIsSelectable(true);
        log.setPadding(dp(12),dp(12),dp(12),dp(12));
        log.setBackground(rounded(PAPER,10,LINE));
        scroll.addView(log,new ScrollView.LayoutParams(-1,-2));
        screen.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        TextView copy=action("复制错误信息",BLUE,Color.WHITE,0,()->{
            android.content.ClipboardManager clipboard=(android.content.ClipboardManager)
                getSystemService(CLIPBOARD_SERVICE);
            if(clipboard!=null){
                clipboard.setPrimaryClip(ClipData.newPlainText("PaperFlow crash",details));
                Toast.makeText(this,"错误信息已复制",Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams cp=lp(-1,dp(48));cp.topMargin=dp(14);
        screen.addView(copy,cp);
        setContentView(screen);
    }
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable rounded(int color,float radius,int border){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));
        if(border!=0)d.setStroke(dp(1),border);return d;
    }
    private RippleDrawable ripple(int fill,float radius,int border){
        return new RippleDrawable(ColorStateList.valueOf(0x192863e8),rounded(fill,radius,border),
            rounded(0xffffffff,radius,0));
    }
    private TextView text(String s,float size,int color,boolean medium){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);t.setIncludeFontPadding(false);
        if(medium)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    private TextView action(String s,int fill,int fg,int border,Runnable click){
        TextView t=text(s,13,fg,true);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(44));
        t.setPadding(dp(12),0,dp(12),0);t.setBackground(ripple(fill,12,border));
        t.setOnClickListener(v->click.run());return t;
    }
    private TextView inlineError(){
        TextView t=text("",12,0xffb42318,false);
        t.setVisibility(View.GONE);
        t.setPadding(dp(12),dp(10),dp(12),dp(10));
        t.setBackground(rounded(0xfffff1f0,12,0xfffecaca));
        return t;
    }
    private void clearInlineError(EditText input,TextView errorView){
        if(input!=null)input.setError(null);
        if(errorView!=null){errorView.setText("");errorView.setVisibility(View.GONE);}
    }
    private void showInlineError(EditText input,TextView errorView,String message){
        if(message==null||message.trim().isEmpty())return;
        if(errorView!=null){
            if(input!=null)input.setError(null);
            errorView.setText(message);errorView.setVisibility(View.VISIBLE);
        }else if(input!=null)input.setError(message);
    }
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w,h);}
    private void gap(LinearLayout l,int width){l.addView(new View(this),lp(dp(width),1));}
    private void divider(LinearLayout l){View v=new View(this);v.setBackgroundColor(LINE);l.addView(v,lp(-1,dp(1)));}
    private void buildUi(){
        root=column();root.setBackgroundColor(BG);
        startupStage="创建界面组件";
        // Attach the root first: Window.getDecorView() is not ready before setContentView().
        setContentView(root);
        startupStage="配置系统状态栏";
        SystemBarCompat.configure(this,root,()->root.post(this::adaptLayout));

        header=column();header.setBackgroundColor(PAPER);
        header.setPadding(dp(16),dp(12),dp(16),dp(12));
        top=row();
        mark=text("P",22,Color.WHITE,true);mark.setGravity(Gravity.CENTER);
        mark.setBackground(rounded(BLUE,12,0));mark.setText("‹");mark.setContentDescription("返回首页");
        mark.setOnClickListener(v->showHome());top.addView(mark,lp(dp(40),dp(40)));gap(top,10);
        LinearLayout brand=column();
        TextView brandName=text("PaperFlow",18,INK,true);
        brandName.setSingleLine(true);
        brandName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        brand.addView(brandName,lp(-1,-2));
        brand.addView(text("‹ 首页 · PDF 工作台",11,MUTED,false),lp(-1,dp(16)));
        brand.setContentDescription("返回 PaperFlow 首页");brand.setOnClickListener(v->showHome());
        top.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        open=action("打开",PAPER,INK,LINE,this::choosePdf);top.addView(open,lp(-2,dp(44)));gap(top,8);
        save=action("导出 PDF",BLUE,Color.WHITE,0,this::chooseSave);top.addView(save,lp(-2,dp(44)));
        header.addView(top,lp(-1,-2));

        docrow=row();docrow.setPadding(0,dp(12),0,0);
        LinearLayout meta=column();
        filename=text(documentName,14,INK,true);filename.setSingleLine(true);
        filename.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        subline=text("本地文件 · 不上传",11,MUTED,false);
        subline.setSingleLine(true);subline.setEllipsize(android.text.TextUtils.TruncateAt.END);
        meta.addView(filename,lp(-1,-2));meta.addView(subline,lp(-1,-2));
        docrow.addView(meta,new LinearLayout.LayoutParams(0,-2,1));
        undo=action("↶",BG,INK,0,()->history(false));undo.setContentDescription("撤销");
        redo=action("↷",BG,INK,0,()->history(true));redo.setContentDescription("重做");
        manage=action("页面",PALE,BLUE,0,this::pageManager);
        docrow.addView(undo,lp(dp(44),dp(44)));gap(docrow,5);
        docrow.addView(redo,lp(dp(44),dp(44)));gap(docrow,5);
        docrow.addView(manage,lp(-2,dp(44)));header.addView(docrow,lp(-1,-2));
        root.addView(header,lp(-1,-2));divider(root);

        workspace=column();controls=column();controls.setBackgroundColor(PAPER);
        viewport=new FrameLayout(this);viewport.setBackgroundColor(0xffe9eef5);
        canvas=new PdfCanvas(this,this);viewport.addView(canvas,new FrameLayout.LayoutParams(-1,-1));
        empty=new ScrollView(this);empty.setFillViewport(true);
        LinearLayout welcomeBox=column();welcomeBox.setGravity(Gravity.CENTER);
        welcomeBox.setPadding(dp(24),dp(16),dp(24),dp(16));
        empty.addView(welcomeBox,new ScrollView.LayoutParams(-1,-2));
        TextView docIcon=text("PDF",22,BLUE,true);docIcon.setGravity(Gravity.CENTER);
        docIcon.setBackground(rounded(PALE,22,0));welcomeBox.addView(docIcon,lp(dp(82),dp(96)));
        TextView welcome=text("让每一页，都可编辑",21,INK,true);welcome.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams wp=lp(-1,dp(44));wp.topMargin=dp(12);welcomeBox.addView(welcome,wp);
        TextView desc=text("整理页面、添加标记、修改普通文本\n所有处理均在设备本地完成",13,MUTED,false);
        desc.setGravity(Gravity.CENTER);desc.setLineSpacing(dp(5),1);welcomeBox.addView(desc,lp(-1,dp(52)));
        TextView choose=action("＋  选择 PDF 文件",BLUE,Color.WHITE,0,this::choosePdf);
        LinearLayout.LayoutParams cp=lp(-2,dp(48));cp.topMargin=dp(18);welcomeBox.addView(choose,cp);
        viewport.addView(empty,new FrameLayout.LayoutParams(-1,-1));
        spinner=new ProgressBar(this);spinner.setIndeterminateTintList(ColorStateList.valueOf(BLUE));
        FrameLayout.LayoutParams sp=new FrameLayout.LayoutParams(dp(32),dp(32),Gravity.CENTER);
        viewport.addView(spinner,sp);spinner.setVisibility(View.GONE);
        workspace.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout nav=column();nav.setBackgroundColor(PAPER);
        nav.setPadding(dp(14),dp(8),dp(14),dp(8));
        LinearLayout navrow=row();
        prev=action("‹  上一页",BG,INK,0,()->turn(-1));next=action("下一页  ›",BG,INK,0,()->turn(1));
        jump=action("0 / 0",PALE,BLUE,0,this::jumpDialog);
        prev.setContentDescription("上一页");next.setContentDescription("下一页");
        jump.setContentDescription("跳转页码");
        jump.setPadding(dp(4),0,dp(4),0);jump.setSingleLine(true);
        navrow.addView(prev,lp(-2,dp(44)));gap(navrow,8);
        navrow.addView(jump,new LinearLayout.LayoutParams(0,dp(44),1));gap(navrow,8);
        navrow.addView(next,lp(-2,dp(44)));nav.addView(navrow,lp(-1,-2));
        chipScroll=new HorizontalScrollView(this);chipScroll.setHorizontalScrollBarEnabled(true);
        chipScroll.setFillViewport(false);
        pageChips=row();pageChips.setPadding(0,dp(7),0,0);
        chipScroll.addView(pageChips,new HorizontalScrollView.LayoutParams(-2,-2));
        nav.addView(chipScroll,lp(-1,-2));
        controls.addView(nav,lp(-1,-2));divider(controls);

        LinearLayout footer=column();footer.setBackgroundColor(PAPER);
        footer.setPadding(dp(12),dp(7),dp(12),dp(8));
        LinearLayout help=row();
        status=text("打开文件后开始编辑",11,MUTED,false);status.setMaxLines(2);
        help.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        toggleTools=action("收起 ▾",PALE,BLUE,0,()->{toolsExpanded=!toolsExpanded;refresh();});help.addView(toggleTools,lp(-2,dp(40)));
        footer.addView(help,lp(-1,-2));
        toolScroll=new HorizontalScrollView(this);
        toolScroll.setFillViewport(true);toolScroll.setHorizontalScrollBarEnabled(true);
        toolGrid=column();toolScroll.addView(toolGrid,new HorizontalScrollView.LayoutParams(-2,-2));
        addTool(PdfCanvas.Tool.BROWSE,"↔","浏览");
        addTool(PdfCanvas.Tool.TEXT,"T","文字");
        addTool(PdfCanvas.Tool.IMAGE,"▧","图片");
        addTool(PdfCanvas.Tool.RECT,"□","矩形");
        addTool(PdfCanvas.Tool.LINE,"╱","直线");
        addTool(PdfCanvas.Tool.INK,"〰","手写");
        addTool(PdfCanvas.Tool.ORIGINAL,"✎","原文");
        addTool(PdfCanvas.Tool.CROP,"⌗","裁剪");
        toolBody=column();
        toolBody.addView(toolScroll,lp(-1,-2));
        LinearLayout properties=row();
        style=action("颜色 / 线宽",PALE,BLUE,0,this::styleDialog);
        properties.addView(style,new LinearLayout.LayoutParams(0,dp(42),1));
        imageEditButton=action("选中图片 · 拖动编辑",PALE,BLUE,0,this::chooseExistingImage);
        LinearLayout.LayoutParams imageEntry=new LinearLayout.LayoutParams(0,dp(42),1);
        imageEntry.leftMargin=dp(4);properties.addView(imageEditButton,imageEntry);
        toolBody.addView(properties,lp(-1,-2));
        // The compact contextual actions remain available when the tools are folded.
        imageActions=row();
        imageActions.setPadding(0,dp(5),0,dp(4));
        imageDelete=action("删除图片",BG,0xffb83c3c,LINE,this::deleteSelectedImage);
        imageDone=action("完成",BLUE,Color.WHITE,0,this::finishImageEditing);
        imageActions.addView(imageDelete,new LinearLayout.LayoutParams(0,dp(42),1));
        gap(imageActions,8);
        imageActions.addView(imageDone,new LinearLayout.LayoutParams(0,dp(42),1));
        footer.addView(imageActions,lp(-1,-2));
        imageActions.setVisibility(View.GONE);
        footer.addView(toolBody,lp(-1,-2));
        footerScroll=new ScrollView(this);footerScroll.setFillViewport(false);
        footerScroll.addView(footer,new ScrollView.LayoutParams(-1,-2));
        controls.addView(footerScroll,lp(-1,-2));
        workspace.addView(controls,lp(-1,-2));
        root.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
        buildHome();
        reflowTools(4);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->adaptLayout());
        root.post(()->{
            root.requestApplyInsets();
            adaptLayout();
        });
        canvas.setInk(color,stroke);
    }
    private void addTool(PdfCanvas.Tool t,String symbol,String name){
        TextView v=text(symbol+"\n"+name,12,MUTED,true);v.setGravity(Gravity.CENTER);
        v.setLineSpacing(dp(3),1);v.setContentDescription(name);
        v.setBackground(ripple(PAPER,12,0));v.setOnClickListener(w->selectTool(t));
        v.setMinWidth(dp(48));v.setMinHeight(dp(50));
        toolButtons.put(t,v);
    }
    private void reflowTools(int columns){
        if(columns==toolColumns)return;
        toolColumns=columns;
        for(TextView v:toolButtons.values()){
            if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);
        }
        toolGrid.removeAllViews();
        LinearLayout line=null;int i=0;
        for(TextView v:toolButtons.values()){
            if(i%columns==0){line=row();toolGrid.addView(line,lp(-1,-2));}
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
            p.setMargins(dp(2),dp(2),dp(2),dp(2));
            line.addView(v,p);i++;
        }
        toolGrid.setMinimumWidth(dp(columns*52));
    }
    private void adaptLayout(){
        if(workspace==null||root.getWidth()==0||root.getHeight()==0)return;
        int w=Math.round((root.getWidth()-root.getPaddingLeft()-root.getPaddingRight())/
            getResources().getDisplayMetrics().density);
        int h=Math.round((root.getHeight()-root.getPaddingTop()-root.getPaddingBottom())/
            getResources().getDisplayMetrics().density);
        if(w==lastLayoutW&&h==lastLayoutH)return;
        lastLayoutW=w;lastLayoutH=h;
        boolean side=LayoutMode.sidePanel(w,h),small=LayoutMode.compact(w,h);
        if(side!=sidePanel){
            sidePanel=side;
            workspace.setOrientation(side?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
            viewport.setLayoutParams(side?new LinearLayout.LayoutParams(0,-1,1):
                new LinearLayout.LayoutParams(-1,0,1));
            controls.setLayoutParams(side?lp(dp(256),-1):lp(-1,-2));
        }
        boolean wideHeader=WorkbenchLayout.wideHeader(w,h);
        if(wideHeader!=headerHorizontal){
            headerHorizontal=wideHeader;
            header.setOrientation(wideHeader?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
            top.setLayoutParams(wideHeader?new LinearLayout.LayoutParams(0,-2,1):lp(-1,-2));
            LinearLayout.LayoutParams d=wideHeader?new LinearLayout.LayoutParams(0,-2,1):lp(-1,-2);
            if(wideHeader)d.leftMargin=dp(16);
            docrow.setLayoutParams(d);
            docrow.setPadding(0,wideHeader?0:dp(8),0,0);
        }
        boolean veryShort=WorkbenchLayout.autoFold(w,h);
        if(veryShort&&!tightHeight){toolsExpanded=false;}
        tightHeight=veryShort;
        compact=small;
        header.setPadding(dp(12),dp(small?6:10),dp(12),dp(small?6:10));
        mark.setVisibility(w<350||side?View.GONE:View.VISIBLE);
        prev.setText(small||side?"‹":"‹ 上一页");
        next.setText(small||side?"›":"下一页 ›");
        chipScroll.setVisibility(count>0&&toolsExpanded&&!small&&!side?View.VISIBLE:View.GONE);
        reflowTools(LayoutMode.toolColumns(w,h));
        toolBody.setVisibility(toolsExpanded?View.VISIBLE:View.GONE);
        updateFooterHeight();
        toggleTools.setText(toolsExpanded?"收起 ▾":"工具 ▴");
        adaptHome(w);
        resizeImageList();
    }
    private void updateFooterHeight(){
        if(footerScroll==null)return;
        int target=sidePanel?0:(compact&&toolsExpanded?
            dp(WorkbenchLayout.compactFooterHeight(lastLayoutH)):LinearLayout.LayoutParams.WRAP_CONTENT);
        float weight=sidePanel?1f:0f;
        LinearLayout.LayoutParams current=(LinearLayout.LayoutParams)footerScroll.getLayoutParams();
        if(current.height!=target||current.weight!=weight)
            footerScroll.setLayoutParams(new LinearLayout.LayoutParams(-1,target,weight));
    }
    private void adaptHome(int width){
        if(homeBody==null||homeConversion==null)return;
        int max=dp(WorkbenchLayout.homeWidth(width));
        ScrollView.LayoutParams body=(ScrollView.LayoutParams)homeBody.getLayoutParams();
        if(body.width!=max){body.width=max;body.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;homeBody.setLayoutParams(body);}
        boolean stack=WorkbenchLayout.stackHome(width,getResources().getConfiguration().fontScale);
        if(homeLocalBadge!=null)homeLocalBadge.setVisibility(stack?View.GONE:View.VISIBLE);
        if(stack==stackedHome)return;
        stackedHome=stack;
        homeConversion.removeAllViews();
        homeConversion.setOrientation(stack?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        if(stack){
            homeConversion.addView(wordCard,lp(-1,-2));
            LinearLayout.LayoutParams second=lp(-1,-2);second.topMargin=dp(10);
            homeConversion.addView(imagesCard,second);
        }else{
            homeConversion.addView(wordCard,new LinearLayout.LayoutParams(0,-2,1));
            gap(homeConversion,10);
            homeConversion.addView(imagesCard,new LinearLayout.LayoutParams(0,-2,1));
        }
    }
    private void enabled(View v,boolean yes){v.setEnabled(yes);v.setAlpha(yes?1f:.42f);}
    private void refresh(){
        filename.setText(documentName+(dirty?"  •":""));
        subline.setText(count==0?"本地文件 · 不上传":
            count+" 页  ·  "+(editable?(dirty?"未导出修改":"本地文档"):"只读文档"));
        enabled(open,!busy);enabled(save,count>0&&!busy);
        enabled(undo,hasUndo&&!busy);enabled(redo,hasRedo&&!busy);
        enabled(manage,count>0&&editable&&!busy);
        enabled(prev,count>0&&page>0&&!busy);enabled(next,count>0&&page<count-1&&!busy);
        enabled(jump,count>0&&!busy);jump.setText(count==0?"0 / 0":(page+1)+" / "+count);
        enabled(style,count>0&&editable&&!busy);
        enabled(imageEditButton,count>0&&editable&&!busy);
        boolean imageMode=tool==PdfCanvas.Tool.IMAGE_EDIT;
        imageActions.setVisibility(imageMode?View.VISIBLE:View.GONE);
        enabled(imageDone,!busy);
        enabled(imageDelete,!busy&&selectedImageId!=null&&canvas.hasPage());
        imageEditButton.setText(imageMode?"图片编辑中":"选中图片 · 拖动编辑");
        toolBody.setVisibility(toolsExpanded?View.VISIBLE:View.GONE);
        updateFooterHeight();
        toggleTools.setText(toolsExpanded?"收起 ▾":"工具 ▴");
        style.setText(tool==PdfCanvas.Tool.TEXT?"文字颜色":"颜色 / 线宽");
        style.setVisibility(tool==PdfCanvas.Tool.TEXT||
            tool==PdfCanvas.Tool.RECT||tool==PdfCanvas.Tool.LINE||tool==PdfCanvas.Tool.INK?View.VISIBLE:View.GONE);
        for(Map.Entry<PdfCanvas.Tool,TextView> e:toolButtons.entrySet()){
            boolean active=e.getKey()==tool;
            e.getValue().setTextColor(active?BLUE:MUTED);
            e.getValue().setBackground(ripple(active?PALE:PAPER,12,0));
            enabled(e.getValue(),count>0&&!busy&&(editable||e.getKey()==PdfCanvas.Tool.BROWSE));
        }
        canvas.setEnabled(!busy&&count>0);
        empty.setVisibility(View.GONE);
        if(count==0)homeVisible=true;
        home.setVisibility(homeVisible?View.VISIBLE:View.GONE);
        header.setVisibility(homeVisible?View.GONE:View.VISIBLE);
        workspace.setVisibility(homeVisible?View.GONE:View.VISIBLE);
        if(homeVisible)refreshHome();
        controls.setVisibility(count>0?View.VISIBLE:View.GONE);
        rebuildChips();
    }
    private void rebuildChips(){
        pageChips.removeAllViews();
        if(count==0){chipScroll.setVisibility(View.GONE);return;}
        chipScroll.setVisibility(compact||sidePanel||!toolsExpanded?View.GONE:View.VISIBLE);
        int start=Math.max(0,Math.min(page-5,count-11)),end=Math.min(count,start+11);
        TextView selected=null;
        for(int i=start;i<end;i++){
            final int n=i;boolean current=i==page;
            TextView chip=action(String.valueOf(i+1),current?BLUE:BG,current?Color.WHITE:MUTED,0,()->go(n));
            chip.setContentDescription("第 "+(i+1)+" 页");
            LinearLayout.LayoutParams p=lp(dp(44),dp(44));p.rightMargin=dp(6);
            pageChips.addView(chip,p);enabled(chip,!busy);
            if(current)selected=chip;
        }
        final TextView focus=selected;
        if(focus!=null)chipScroll.post(()->chipScroll.smoothScrollTo(
            Math.max(0,focus.getLeft()-chipScroll.getWidth()/2+focus.getWidth()/2),0));
    }
    private void applyState(State s){
        page=PageMath.index(s.page,s.count);count=s.count;editable=s.edit;hasUndo=s.undo;hasRedo=s.redo;
        if(!editable){releaseImage();selectedImageId=null;tool=PdfCanvas.Tool.BROWSE;canvas.setTool(tool);}
    }
    private void setStatus(String s){
        status.setText(s);if(homeProgressText!=null&&busy)homeProgressText.setText(s);
    }
    private String toolHelp(){
        switch(tool){
            case TEXT:return "轻点页面放置文字";
            case IMAGE:return "在页面拖出图片区域，或轻点快速放置";
            case IMAGE_EDIT:
                if(selectedImageId!=null)return "拖图片移动 · 四角缩放 · 圆形手柄旋转";
                return canvas.hasPage()&&!canvas.hasEditableImages()?
                    "本页没有可编辑图片，展开工具添加图片":"点击页面图片选中 · 双指缩放页面";
            case RECT:return "拖动绘制矩形 · 双指缩放";
            case LINE:return "拖动绘制直线";
            case INK:return "在页面手写 · 每笔可撤销";
            case ORIGINAL:return recognitionWarning!=null?recognitionWarning:"点击蓝框编辑 · 按住拖动文字 · 双指缩放";
            case CROP:return "拖出需要保留的区域";
            default:return editable?"点击图片编辑 · 左右滑动翻页 · 双指缩放":"左右滑动翻页 · 双指缩放 · 点击页码跳转";
        }
    }
    private <T> void task(String message,Callable<T> job,Done<T> done){
        task(message,job,done,this::showError);
    }
    private <T> void task(String message,Callable<T> job,Done<T> done,Done<Throwable> failed){
        if(busy)return;
        final int previousPage=page;
        busy=true;spinner.setVisibility(View.VISIBLE);setStatus(message);refresh();
        if(homeVisible&&home!=null)home.post(()->home.scrollTo(0,0));
        worker.execute(()->{
            try{
                T value=job.call();
                runOnUiThread(()->{
                    if(destroyed){if(value instanceof Bitmap)((Bitmap)value).recycle();return;}
                    busy=false;spinner.setVisibility(View.GONE);done.accept(value);refresh();
                });
            }catch(Exception|OutOfMemoryError e){
                final State recovered=new State(editor,previousPage);
                runOnUiThread(()->{
                    if(destroyed)return;
                    busy=false;spinner.setVisibility(View.GONE);
                    applyState(recovered);
                    if(count==0){documentName="未打开文档";dirty=false;convertedDocument=false;canvas.setPage(null,null);}
                    refresh();
                    setStatus(count==0?"请选择 PDF 文件":toolHelp());
                    if(count>0&&(!canvas.hasPage()||tool==PdfCanvas.Tool.IMAGE_EDIT))requestRender(false);
                    failed.accept(e);
                });
            }
        });
    }
    private void showError(Throwable e){
        if(destroyed||isFinishing())return;
        String m=e.getMessage();
        if(e instanceof OutOfMemoryError)m="文件或图片过大，请尝试较小的文件。";
        if(m==null||m.trim().isEmpty())m=e.getClass().getSimpleName();
        new AlertDialog.Builder(this).setTitle("操作未完成").setMessage(m)
            .setPositiveButton("知道了",null).show();
    }
    private void requestRender(){requestRender(true);}
    private void requestRender(boolean resetView){
        if(count==0||destroyed)return;
        final int index=page,token=renderGate.issue();
        final boolean extract=tool==PdfCanvas.Tool.ORIGINAL;
        final boolean imageMode=tool==PdfCanvas.Tool.IMAGE_EDIT;
        final boolean collectImages=editable;
        final String selection=imageMode?selectedImageId:null;
        recognitionWarning=null;
        canvas.setPage(null,null,resetView);canvas.setTool(tool);enabled(imageDelete,false);
        spinner.setVisibility(View.VISIBLE);setStatus("正在加载第 "+(index+1)+" 页…");
        worker.execute(()->{
            if(!renderGate.isCurrent(token))return;
            try{
                PdfEditor.Rendered rendered=editor.render(index,extract,collectImages,selection);
                runOnUiThread(()->{
                    if(destroyed||!renderGate.isCurrent(token)){
                        rendered.recycle();return;
                    }
                    canvas.setPage(rendered,false);canvas.setTool(tool);
                    if(imageMode)selectedImageId=rendered.selectedImage==null?null:rendered.selectedImage.id;
                    recognitionWarning=rendered.textWarning;
                    spinner.setVisibility(busy?View.VISIBLE:View.GONE);setStatus(toolHelp());
                    enabled(imageDelete,!busy&&selectedImageId!=null&&canvas.hasPage());
                });
            }catch(Exception|OutOfMemoryError e){
                runOnUiThread(()->{
                    if(destroyed||!renderGate.isCurrent(token))return;
                    spinner.setVisibility(View.GONE);
                    if(imageMode&&selection!=null){
                        selectedImageId=null;requestRender(false);
                    }else setStatus("此页渲染失败，可继续翻页");
                    showError(e);
                });
            }
        });
    }
    private void go(int requested){
        if(busy||count==0)return;
        int n=PageMath.index(requested,count);
        if(n==page&&canvas.hasPage())return;
        selectedImageId=null;page=n;refresh();requestRender();
    }
    @Override public void turn(int delta){go(page+delta);}
    private void jumpDialog(){numberDialog("跳转到页面","输入 1–"+count+" 的页码",page+1,n->go(n-1));}
    private void numberDialog(String title,String hint,int value,Done<Integer> done){
        EditText input=new EditText(this);input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine(true);input.setText(String.valueOf(value));input.selectAll();
        LinearLayout box=dialogBox();box.addView(text(hint,13,MUTED,false),lp(-1,dp(28)));
        box.addView(input,lp(-1,-2));
        AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setView(box)
            .setNegativeButton("取消",null).setPositiveButton("确定",null).create();
        d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{
            try{
                int n=Integer.parseInt(input.getText().toString());
                if(n<1||n>count){input.setError("请输入有效页码");return;}
                d.dismiss();done.accept(n);
            }catch(NumberFormatException e){input.setError("请输入页码");}
        }));d.show();
    }
    private LinearLayout dialogBox(){
        LinearLayout b=column();b.setPadding(dp(24),dp(8),dp(24),dp(8));return b;
    }

    // V1.16: home and local conversion tools are separate from the original PDF workspace.
    private void buildHome(){
        home=new ScrollView(this);home.setFillViewport(true);home.setClipToPadding(false);
        LinearLayout box=column();homeBody=box;box.setPadding(dp(20),dp(20),dp(20),dp(24));
        LinearLayout brand=row();
        TextView logo=text("P",24,Color.WHITE,true);logo.setGravity(Gravity.CENTER);
        logo.setBackground(rounded(BLUE,14,0));brand.addView(logo,lp(dp(48),dp(48)));gap(brand,12);
        LinearLayout label=column();
        label.addView(text("PaperFlow",22,INK,true),lp(-1,-2));
        label.addView(text("PDF 全能工作台",12,MUTED,false),lp(-1,-2));
        brand.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        TextView local=text("本地处理",11,0xff08795d,true);homeLocalBadge=local;local.setGravity(Gravity.CENTER);
        local.setBackground(rounded(0xffe2f5ec,10,0));local.setPadding(dp(10),0,dp(10),0);
        brand.addView(local,lp(-2,dp(32)));
        box.addView(brand,lp(-1,-2));
        homeHeading(box,"让每一页，都可编辑",23,INK,22);
        homeHeading(box,"打开、转换与整理你的文档。",13,MUTED,7);
        LinearLayout hero=column();hero.setPadding(dp(18),dp(18),dp(18),dp(18));
        hero.setBackground(rounded(BLUE,20,0));
        TextView icon=text("PDF",19,BLUE,true);icon.setGravity(Gravity.CENTER);
        icon.setBackground(rounded(Color.WHITE,12,0));hero.addView(icon,lp(dp(62),dp(48)));
        homeHeading(hero,"打开并编辑 PDF",20,Color.WHITE,14);
        homeHeading(hero,"原文、图片、标记和页面管理",13,0xffdce8ff,8);
        homePdf=action("选择 PDF 文件  ›",Color.WHITE,BLUE,0,this::choosePdf);
        homePdf.setMinHeight(dp(48));
        LinearLayout.LayoutParams hp=lp(-1,-2);hp.topMargin=dp(18);hero.addView(homePdf,hp);homePdf.setContentDescription("选择 PDF 文件");
        LinearLayout.LayoutParams heroParams=lp(-1,-2);heroParams.topMargin=dp(18);box.addView(hero,heroParams);
        homeResume=action("继续编辑当前文档",PALE,BLUE,0,()->{
            if(busy||count==0)return;
            homeVisible=false;refresh();if(!canvas.hasPage())requestRender(false);
        });
        homeResume.setMaxLines(2);homeResume.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams resume=lp(-1,-2);resume.topMargin=dp(10);box.addView(homeResume,resume);
        homeHeading(box,"文件转换",17,INK,24);
        LinearLayout conversion=row();homeConversion=conversion;conversion.setGravity(Gravity.TOP);
        wordCard=conversionCard("W","Word 转 PDF","DOCX · 离线文档转换",0xffe8efff,BLUE);
        homeWord=action("选择 Word",PALE,BLUE,0,this::chooseWord);
        wordCard.addView(homeWord,lp(-1,-2));
        imagesCard=conversionCard("▧","图片转 PDF","多张图片 · 合并分页",0xffe1f5ea,0xff148360);
        homeImages=action("选择图片",0xffe1f5ea,0xff08795d,0,()->{
            if(busy)return;confirmReplace(()->{imageDrafts.clear();chooseConversionImages();});
        });
        imagesCard.addView(homeImages,lp(-1,-2));
        conversion.addView(wordCard,new LinearLayout.LayoutParams(0,-2,1));gap(conversion,10);
        conversion.addView(imagesCard,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams cv=lp(-1,-2);cv.topMargin=dp(12);box.addView(conversion,cv);
        LinearLayout progressRow=row();progressRow.setPadding(0,dp(12),0,0);
        homeProgress=new ProgressBar(this);homeProgress.setIndeterminateTintList(ColorStateList.valueOf(BLUE));
        progressRow.addView(homeProgress,lp(dp(25),dp(25)));gap(progressRow,10);
        homeProgressText=text("",13,MUTED,false);homeProgressText.setMaxLines(3);
        progressRow.addView(homeProgressText,new LinearLayout.LayoutParams(0,-2,1));
        homeCancel=action("取消",PAPER,BLUE,LINE,this::cancelConversion);
        progressRow.addView(homeCancel,lp(-2,dp(44)));
        box.addView(progressRow,3,lp(-1,-2));progressRow.setVisibility(View.GONE);
        LinearLayout recentHead=row();recentHead.setPadding(0,dp(22),0,dp(6));
        recentHead.addView(text("最近使用",17,INK,true),new LinearLayout.LayoutParams(0,-2,1));
        homeClear=action("清空",BG,MUTED,0,this::clearRecent);recentHead.addView(homeClear,lp(-2,dp(44)));
        box.addView(recentHead,lp(-1,-2));
        recentRows=column();recentRows.setBackground(rounded(PAPER,16,LINE));box.addView(recentRows,lp(-1,-2));
        homeHeading(box,"PaperFlow  1.19  ·  文件内容不上传",11,MUTED,20);
        home.addView(box,new ScrollView.LayoutParams(-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        root.addView(home,new LinearLayout.LayoutParams(-1,0,1));
    }
    private void homeHeading(LinearLayout box,String s,int size,int color,int top){
        TextView t=text(s,size,color,size>=17);t.setLineSpacing(dp(3),1);
        LinearLayout.LayoutParams p=lp(-1,-2);p.topMargin=dp(top);box.addView(t,p);
    }
    private LinearLayout conversionCard(String icon,String title,String desc,int tint,int fg){
        LinearLayout card=column();card.setPadding(dp(12),dp(14),dp(12),dp(12));
        card.setBackground(rounded(PAPER,16,LINE));
        TextView mark=text(icon,23,fg,true);mark.setGravity(Gravity.CENTER);
        mark.setBackground(rounded(tint,12,0));card.addView(mark,lp(dp(46),dp(46)));
        homeHeading(card,title,16,INK,11);
        TextView detail=text(desc,11,MUTED,false);detail.setGravity(Gravity.TOP);detail.setMinHeight(dp(42));
        LinearLayout.LayoutParams p=lp(-1,-2);p.topMargin=dp(7);card.addView(detail,p);
        return card;
    }
    private void showHome(){
        if(busy||destroyed)return;
        renderGate.invalidate();
        if(tool==PdfCanvas.Tool.IMAGE_EDIT){
            selectedImageId=null;tool=PdfCanvas.Tool.BROWSE;canvas.setTool(tool);canvas.setPage(null,null,false);
        }
        homeVisible=true;refresh();
    }
    private void refreshHome(){
        if(home==null)return;
        enabled(homePdf,!busy);enabled(homeWord,!busy);enabled(homeImages,!busy);
        enabled(homeResume,!busy&&count>0);enabled(homeClear,!busy);
        homeResume.setVisibility(count>0?View.VISIBLE:View.GONE);
        homeResume.setText("继续编辑 · "+documentName+(dirty?"（未导出）":""));
        ((View)homeProgress.getParent()).setVisibility(busy?View.VISIBLE:View.GONE);
        homeCancel.setVisibility(activeConversion!=null&&busy?View.VISIBLE:View.GONE);
        enabled(homeCancel,activeConversion!=null&&!activeConversion.isCancelled());
        if(busy)homeProgressText.setText(status.getText());
        rebuildRecent();
    }
    private void confirmReplace(Runnable next){
        if(busy||destroyed)return;
        if(dirty)new AlertDialog.Builder(this).setTitle("打开新文档？")
            .setMessage("当前文档还未导出。成功转换新文档后，当前修改将被替换。")
            .setNegativeButton("取消",null).setPositiveButton("继续",(d,w)->next.run()).show();
        else next.run();
    }
    private void openPdfUri(Uri uri,int flags){
        if(busy||destroyed)return;
        renderGate.invalidate();
        task("正在打开 PDF…",()->{
            String n=name(uri);
            try(InputStream in=getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException("无法读取文件");
                editor.open(in);return new ConversionResult(new State(editor,0),n,"");
            }
        },result->{
            releaseImage();selectedImageId=null;applyState(result.state);documentName=result.name;dirty=false;
            convertedDocument=false;homeVisible=false;tool=PdfCanvas.Tool.BROWSE;
            rememberRecent(uri,result.name,flags);refresh();requestRender();
        });
    }
    private org.json.JSONArray recents(){
        try{return new org.json.JSONArray(getSharedPreferences("paperflow_home",MODE_PRIVATE).getString("recent","[]"));}
        catch(org.json.JSONException e){return new org.json.JSONArray();}
    }
    private void rememberRecent(Uri uri,String n,int flags){
        if(uri==null)return;
        // A recent entry is useful after app restart only if its read permission persists.
        if((flags&Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0){
            try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
            catch(SecurityException|IllegalArgumentException ignored){}
        }
        boolean retained=false;
        try{
            for(UriPermission p:getContentResolver().getPersistedUriPermissions()){
                if(uri.equals(p.getUri())&&p.isReadPermission()){retained=true;break;}
            }
        }catch(RuntimeException ignored){return;}
        if(!retained)return;
        try{
            org.json.JSONArray previous=recents(),next=new org.json.JSONArray();
            org.json.JSONObject first=new org.json.JSONObject();first.put("uri",uri.toString());first.put("name",n);
            next.put(first);
            for(int i=0;i<previous.length();i++){
                org.json.JSONObject e=previous.optJSONObject(i);
                if(e==null||uri.toString().equals(e.optString("uri")))continue;
                if(next.length()<8)next.put(e);else releaseRecentGrant(e.optString("uri"));
            }
            getSharedPreferences("paperflow_home",MODE_PRIVATE).edit().putString("recent",next.toString()).apply();
        }catch(org.json.JSONException ignored){}
    }
    private void releaseRecentGrant(String value){
        try{getContentResolver().releasePersistableUriPermission(Uri.parse(value),Intent.FLAG_GRANT_READ_URI_PERMISSION);}
        catch(SecurityException|IllegalArgumentException ignored){}
    }
    private void clearRecent(){
        if(busy)return;
        org.json.JSONArray a=recents();
        for(int i=0;i<a.length();i++){
            org.json.JSONObject e=a.optJSONObject(i);if(e!=null)releaseRecentGrant(e.optString("uri"));
        }
        getSharedPreferences("paperflow_home",MODE_PRIVATE).edit().remove("recent").apply();rebuildRecent();
    }
    private void rebuildRecent(){
        recentRows.removeAllViews();
        org.json.JSONArray a=recents();
        if(a.length()==0){
            TextView empty=text("打开或保存的 PDF 会显示在这里。",12,MUTED,false);
            empty.setPadding(dp(14),dp(18),dp(14),dp(18));recentRows.addView(empty,lp(-1,-2));
            return;
        }
        for(int i=0;i<a.length();i++){
            org.json.JSONObject e=a.optJSONObject(i);if(e==null)continue;
            String n=e.optString("name","PDF 文档"),value=e.optString("uri");
            if(value.isEmpty())continue;
            Uri uri=Uri.parse(value);
            LinearLayout entry=row();entry.setPadding(dp(12),dp(8),dp(12),dp(8));
            entry.setBackground(ripple(PAPER,12,0));
            TextView pdf=text("PDF",12,0xffb74747,true);pdf.setGravity(Gravity.CENTER);
            pdf.setBackground(rounded(0xffffeded,9,0));entry.addView(pdf,lp(dp(46),dp(44)));gap(entry,10);
            LinearLayout info=column();TextView name=text(n,13,INK,true);
            name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            info.addView(name,lp(-1,-2));info.addView(text("本地 PDF",11,MUTED,false),lp(-1,-2));
            entry.addView(info,new LinearLayout.LayoutParams(0,-2,1));entry.addView(text("›",22,MUTED,true),lp(dp(18),dp(40)));
            entry.setOnClickListener(v->confirmReplace(()->openPdfUri(uri,0)));
            enabled(entry,!busy);recentRows.addView(entry,lp(-1,-2));
            if(i+1<a.length())divider(recentRows);
        }
    }
    private void chooseWord(){
        confirmReplace(()->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document","application/msword"});
            i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try{startActivityForResult(i,WORD);}
            catch(ActivityNotFoundException|SecurityException e){showError(new IOException("设备上没有可用的 Word 文件选择器",e));}
        });
    }
    private static String convertedName(String name){
        String n=name.replaceFirst("(?i)\\.(docx?|pdf)$","").trim();
        return (n.isEmpty()?"文档":n)+".pdf";
    }
    private static final class ConversionResult {
        final State state;final String name,warning;
        ConversionResult(State s,String n,String w){state=s;name=n;warning=w;}
    }
    private void cancelConversion(){
        ConversionSession session=activeConversion;
        if(session==null||!busy)return;
        if(session.cancel()){
            enabled(homeCancel,false);setStatus("正在取消，保留原文档…");
        }else{
            enabled(homeCancel,false);setStatus("正在打开生成的 PDF…");
        }
    }
    private void convertWord(Uri uri){
        if(busy||destroyed)return;
        renderGate.invalidate();
        final ConversionSession session=new ConversionSession();activeConversion=session;
        task("正在将 Word 转为 PDF…",()->{
            String n=name(uri);session.check();
            if(n.toLowerCase(Locale.ROOT).endsWith(".doc"))
                throw new IOException("暂不支持旧版 .doc 二进制格式。请用 Word 或 WPS 另存为 .docx 后再转换。");
            File docx=File.createTempFile("paperflow-word-",".docx",getCacheDir());
            File pdf=null;
            try{
                pdf=File.createTempFile("paperflow-converted-",".pdf",getCacheDir());
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new IOException("无法读取 Word 文件");DocxPackage.copy(in,docx,session);
                }
                DocxPdfConverter.Result result=DocxPdfConverter.convert(docx,pdf,session);
                session.beginCommit();
                try(InputStream in=new FileInputStream(pdf)){editor.open(in);}
                return new ConversionResult(new State(editor,0),convertedName(n),result.warning);
            }finally{docx.delete();if(pdf!=null)pdf.delete();}
        },result->{
            activeConversion=null;
            finishConversion(result.state,result.name);
            if(!result.warning.isEmpty())new AlertDialog.Builder(this).setTitle("Word 转换完成")
                .setMessage("请核对排版后点击「导出 PDF」保存。\n\n"+result.warning)
                .setPositiveButton("查看 PDF",null).show();
        },error->{
            activeConversion=null;refresh();
            if(session.isCancelled())Toast.makeText(this,"已取消转换，原文档未修改",Toast.LENGTH_SHORT).show();
            else showError(error);
        });
    }
    private void finishConversion(State s,String n){
        releaseImage();selectedImageId=null;applyState(s);documentName=n;dirty=true;
        convertedDocument=true;homeVisible=false;tool=PdfCanvas.Tool.BROWSE;
        refresh();requestRender();
        Toast.makeText(this,"已生成 "+count+" 页 PDF，点击导出保存",Toast.LENGTH_LONG).show();
    }
    private void chooseConversionImages(){
        if(busy||destroyed||imagePickerPending)return;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{imagePickerPending=true;startActivityForResult(i,IMAGES_TO_PDF);}
        catch(ActivityNotFoundException|SecurityException e){imagePickerPending=false;showError(new IOException("设备上没有可用的图片文件选择器",e));}
    }
    private void receiveImages(Intent data){
        ArrayList<Uri> incoming=new ArrayList<>();
        ClipData clip=data.getClipData();
        if(clip!=null)for(int i=0;i<clip.getItemCount();i++){
            Uri u=clip.getItemAt(i).getUri();if(u!=null)incoming.add(u);
        }
        else if(data.getData()!=null)incoming.add(data.getData());
        int accepted=0;
        for(Uri u:incoming){
            if(imageDrafts.size()>=ImagePdfConverter.MAX_IMAGES)break;
            imageDrafts.add(new ImageDraft(u,"图片"));accepted++;
        }
        if(accepted<incoming.size())
            Toast.makeText(this,"单次最多 "+ImagePdfConverter.MAX_IMAGES+" 张图片，超出部分未添加",Toast.LENGTH_LONG).show();
        if(incoming.isEmpty())return;
        if(imageDialog==null)showImageOptions();else refreshImageRows();
    }
    private static final String[] PAPER_CHOICES={"A4","A5","Letter","原图比例"};
    private static final String[] DIRECTION_CHOICES={"自动","纵向","横向"};
    private static final String[] QUALITY_CHOICES={"压缩","高清","无损（限尺寸）"};
    private static final String[] MARGIN_CHOICES={"无边距","窄边距","标准边距"};
    private Spinner conversionChoice(LinearLayout box,String label,String[] values,int selected){
        LinearLayout r=column();r.setPadding(0,dp(6),0,dp(6));
        r.addView(text(label,13,INK,true),lp(-1,-2));
        Spinner spinner=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);spinner.setSelection(selected);spinner.setContentDescription(label);
        r.addView(spinner,lp(-1,dp(48)));box.addView(r,lp(-1,-2));return spinner;
    }
    private String imageSummary(){
        return PAPER_CHOICES[imagePaper]+" · "+DIRECTION_CHOICES[imageDirection]+" · "+
            QUALITY_CHOICES[imageQuality]+" · "+MARGIN_CHOICES[imageMargin];
    }
    private void showImageSettings(){
        if(imageDialog==null||busy)return;
        ScrollView scroll=new ScrollView(this);
        LinearLayout box=column();box.setPadding(dp(20),dp(4),dp(20),dp(12));
        Spinner paper=conversionChoice(box,"页面尺寸",PAPER_CHOICES,imagePaper);
        Spinner direction=conversionChoice(box,"页面方向",DIRECTION_CHOICES,imageDirection);
        Spinner quality=conversionChoice(box,"图片质量",QUALITY_CHOICES,imageQuality);
        Spinner margin=conversionChoice(box,"页面边距",MARGIN_CHOICES,imageMargin);
        homeHeading(box,"每张图片占一页、等比居中。超大图片会按安全像素上限缩小。无损档不会再次 JPEG 压缩，但不保证保留全部原始像素。",12,MUTED,6);
        scroll.addView(box,new ScrollView.LayoutParams(-1,-2));
        new AlertDialog.Builder(this).setTitle("PDF 转换设置").setView(scroll)
            .setNegativeButton("取消",null).setPositiveButton("应用",(d,w)->{
                imagePaper=paper.getSelectedItemPosition();imageDirection=direction.getSelectedItemPosition();
                imageQuality=quality.getSelectedItemPosition();imageMargin=margin.getSelectedItemPosition();
                if(imageSettingsSummary!=null)imageSettingsSummary.setText(imageSummary());
            }).show();
    }
    private void resizeImageList(){
        if(imageList==null)return;
        int height=lastLayoutH>0?lastLayoutH:getResources().getConfiguration().screenHeightDp;
        boolean shortScreen=height<400;
        if(imageSettingsSummary!=null)imageSettingsSummary.setVisibility(shortScreen?View.GONE:View.VISIBLE);
        if(imageSettingsCompact!=null)imageSettingsCompact.setVisibility(shortScreen?View.VISIBLE:View.GONE);
        if(imageHelp!=null)imageHelp.setVisibility(shortScreen?View.GONE:View.VISIBLE);
        int desired=dp(WorkbenchLayout.imageListHeight(height));
        ViewGroup.LayoutParams p=imageList.getLayoutParams();
        if(p!=null&&p.height!=desired){p.height=desired;imageList.setLayoutParams(p);}
    }
    private void showImageOptions(){
        if(imageDialog!=null||imageDrafts.isEmpty()||destroyed||isFinishing())return;
        LinearLayout box=column();box.setPadding(dp(16),dp(4),dp(16),dp(8));
        LinearLayout head=row();
        imageCount=text("",13,INK,true);head.addView(imageCount,new LinearLayout.LayoutParams(0,-2,1));
        TextView add=action("＋ 添加",PALE,BLUE,0,this::chooseConversionImages);
        head.addView(add,lp(-2,dp(44)));gap(head,5);
        imageSettingsCompact=action("设置",BG,BLUE,LINE,this::showImageSettings);
        head.addView(imageSettingsCompact,lp(-2,dp(44)));box.addView(head,lp(-1,-2));
        imageSettingsSummary=action(imageSummary(),BG,BLUE,LINE,this::showImageSettings);
        imageSettingsSummary.setContentDescription("打开 PDF 转换设置");
        imageSettingsSummary.setMaxLines(3);
        LinearLayout.LayoutParams settings=lp(-1,-2);settings.topMargin=dp(6);
        box.addView(imageSettingsSummary,settings);
        imageHelp=text("点击设置调整尺寸及画质；长按图片拖动，或用箭头排序。",11,MUTED,false);
        LinearLayout.LayoutParams helpParams=lp(-1,-2);helpParams.topMargin=dp(5);box.addView(imageHelp,helpParams);
        imageList=new ListView(this);imageList.setDividerHeight(dp(1));
        imageList.setCacheColorHint(Color.TRANSPARENT);
        imageAdapter=new BaseAdapter(){
            @Override public int getCount(){return imageDrafts.size();}
            @Override public Object getItem(int position){return imageDrafts.get(position);}
            @Override public long getItemId(int position){return position;}
            @Override public boolean areAllItemsEnabled(){return false;}
            @Override public boolean isEnabled(int position){return true;}
            @Override public View getView(int position,View old,ViewGroup parent){
                // Only create views for visible rows; no 200-item view hierarchy.
                return buildImageRow(imageDrafts.get(position),position);
            }
        };
        imageList.setItemsCanFocus(true);imageList.setAdapter(imageAdapter);
        LinearLayout.LayoutParams listParams=lp(-1,dp(220));listParams.topMargin=dp(6);
        box.addView(imageList,listParams);resizeImageList();
        AlertDialog dialog=new AlertDialog.Builder(this).setView(box)
            .setNegativeButton("取消",null).setPositiveButton("生成 PDF",null).create();
        imageDialog=dialog;dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d->{
            if(imageDialog==dialog){
                imageDialog=null;imageList=null;imageAdapter=null;imageCount=null;imageSettingsSummary=null;imageSettingsCompact=null;imageHelp=null;
                if(!imageConverting)imageDrafts.clear();
            }
        });
        dialog.setOnShowListener(d->{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->startImageConversion());
            refreshImageRows();
        });
        dialog.show();
    }
    private void moveImage(ImageDraft item,int target){
        int from=imageDrafts.indexOf(item);
        if(from<0||target<0||target>=imageDrafts.size()||from==target)return;
        imageDrafts.remove(from);imageDrafts.add(target,item);refreshImageRows();
        if(imageList!=null)imageList.smoothScrollToPosition(target);
    }
    private void refreshImageRows(){
        if(imageList==null||imageDialog==null)return;
        imageCount.setText("图片转 PDF\n已选择 "+imageDrafts.size()+" 张");
        TextView positive=imageDialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if(positive!=null){positive.setEnabled(!imageDrafts.isEmpty());positive.setText("生成 PDF（"+imageDrafts.size()+"）");}
        imageAdapter.notifyDataSetChanged();
    }
    private View buildImageRow(ImageDraft item,int index){
        LinearLayout card=column();card.setPadding(dp(6),dp(6),dp(6),dp(4));
        card.setBackground(rounded(index%2==0?BG:PAPER,8,0));
        LinearLayout r=row();
        ImageView thumbnail=new ImageView(this);thumbnail.setScaleType(ImageView.ScaleType.FIT_CENTER);
        thumbnail.setBackground(rounded(0xffe1e8f3,8,0));thumbnail.setRotation(item.rotation);
        thumbnail.setContentDescription("长按拖动第 "+(index+1)+" 张图片");
        if(item.thumb!=null)thumbnail.setImageBitmap(item.thumb);
        r.addView(thumbnail,lp(dp(48),dp(48)));gap(r,8);
        TextView title=text((index+1)+". "+item.name+"\n"+item.rotation+"°",12,INK,false);
        title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        r.addView(title,new LinearLayout.LayoutParams(0,-2,1));card.addView(r,lp(-1,-2));
        LinearLayout actions=row();
        TextView up=smallImageAction("↑","上移",()->moveImage(item,imageDrafts.indexOf(item)-1));
        TextView down=smallImageAction("↓","下移",()->moveImage(item,imageDrafts.indexOf(item)+1));
        TextView rotate=smallImageAction("↻","旋转 90 度",()->{item.rotation=(item.rotation+90)%360;refreshImageRows();});
        TextView remove=smallImageAction("×","移除",()->{imageDrafts.remove(item);refreshImageRows();});
        for(TextView button:new TextView[]{up,down,rotate,remove}){
            LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(0,dp(48),1);ap.setMargins(dp(2),dp(2),dp(2),0);
            actions.addView(button,ap);
        }
        card.addView(actions,lp(-1,-2));
        enabled(up,index>0);enabled(down,index+1<imageDrafts.size());
        View.OnLongClickListener drag=v->card.startDragAndDrop(ClipData.newPlainText("image",""),
            new View.DragShadowBuilder(card),item,0);
        thumbnail.setOnLongClickListener(drag);title.setOnLongClickListener(drag);
        card.setOnDragListener((v,event)->{
            Object state=event.getLocalState();
            if(!(state instanceof ImageDraft)||!imageDrafts.contains(state))return false;
            if(event.getAction()==DragEvent.ACTION_DRAG_ENTERED)v.setBackground(rounded(PALE,8,BLUE));
            else if(event.getAction()==DragEvent.ACTION_DRAG_EXITED||event.getAction()==DragEvent.ACTION_DRAG_ENDED)
                v.setBackground(rounded(BG,8,0));
            else if(event.getAction()==DragEvent.ACTION_DROP){
                int target=imageDrafts.indexOf(item);ImageDraft from=(ImageDraft)state;
                v.post(()->moveImage(from,target));return true;
            }
            return true;
        });
        if(!item.queued&&!destroyed){
            item.queued=true;
            thumbnailWorker.execute(()->{
                Bitmap thumb=null;
                String displayName=name(item.uri);
                try{thumb=ImagePdfConverter.decode(()->getContentResolver().openInputStream(item.uri),128,16384,0);}
                catch(Exception|OutOfMemoryError ignored){}
                final Bitmap result=thumb;final String loadedName=displayName;
                runOnUiThread(()->{
                    if(destroyed||!imageDrafts.contains(item)){if(result!=null)result.recycle();return;}
                    item.thumb=result;
                    if(!"document.pdf".equals(loadedName))item.name=loadedName;
                    if(imageAdapter!=null)imageAdapter.notifyDataSetChanged();
                });
            });
        }
        return card;
    }
    private TextView smallImageAction(String icon,String desc,Runnable callback){
        TextView t=action(icon,PAPER,BLUE,LINE,callback);t.setPadding(0,0,0,0);
        t.setTextSize(17);t.setContentDescription(desc);return t;
    }
    private void startImageConversion(){
        if(busy||imageDialog==null||imageDrafts.isEmpty())return;
        float margin=imageMargin==1?12:imageMargin==2?30:0;
        ImagePdfConverter.Options options=new ImagePdfConverter.Options(imagePaper,imageDirection,imageQuality,margin);
        List<ImagePdfConverter.Item> items=new ArrayList<>();
        for(ImageDraft item:imageDrafts)items.add(new ImagePdfConverter.Item(item.uri,item.rotation));
        imageConverting=true;
        AlertDialog closing=imageDialog;
        imageDialog=null;imageList=null;imageAdapter=null;imageCount=null;imageSettingsSummary=null;imageSettingsCompact=null;imageHelp=null;
        closing.dismiss();renderGate.invalidate();
        final ConversionSession session=new ConversionSession();activeConversion=session;
        task("正在生成图片 PDF…",()->{
            File pdf=File.createTempFile("paperflow-images-",".pdf",getCacheDir());
            try{
                ImagePdfConverter.convert(getContentResolver(),items,options,pdf,getCacheDir(),(done,total)->
                    runOnUiThread(()->{if(!destroyed&&busy&&!session.isCancelled())setStatus("正在生成第 "+done+" / "+total+" 页…");}),session);
                session.beginCommit();
                try(InputStream in=new FileInputStream(pdf)){editor.open(in);}
                return new State(editor,0);
            }finally{pdf.delete();}
        },s->{
            activeConversion=null;imageConverting=false;imageDrafts.clear();
            String stamp=new java.text.SimpleDateFormat("yyyyMMdd_HHmm",Locale.ROOT).format(new Date());
            finishConversion(s,"图片_"+stamp+".pdf");
        },e->{
            activeConversion=null;imageConverting=false;refresh();showImageOptions();
            if(session.isCancelled())Toast.makeText(this,"已取消，已保留图片顺序和设置",Toast.LENGTH_SHORT).show();
            else showError(e);
        });
    }

    private void choosePdf(){
        if(busy||destroyed)return;
        Runnable picker=()->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("application/pdf");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try{startActivityForResult(i,OPEN);}
            catch(ActivityNotFoundException|SecurityException e){showError(new IOException("设备上没有可用的 PDF 文件选择器",e));}
        };
        if(dirty)new AlertDialog.Builder(this).setTitle("打开新文件？")
            .setMessage("当前修改尚未导出。继续打开会丢弃这些修改。")
            .setNegativeButton("取消",null).setPositiveButton("继续",(d,w)->picker.run()).show();
        else picker.run();
    }
    private void chooseSave(){
        if(count==0||busy)return;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType("application/pdf");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        i.putExtra(Intent.EXTRA_TITLE,convertedDocument?documentName:documentName.replaceFirst("(?i)\\.pdf$","")+"_edited.pdf");
        try{startActivityForResult(i,SAVE);}
        catch(ActivityNotFoundException|SecurityException e){showError(new IOException("设备上没有可用的保存文件选择器",e));}
    }
    private String name(Uri uri){
        try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()&&c.getString(0)!=null&&!c.getString(0).trim().isEmpty())return c.getString(0);
        }catch(Exception ignored){}
        return "document.pdf";
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==IMAGES_TO_PDF){
            imagePickerPending=false;
            if(result==RESULT_OK&&data!=null)receiveImages(data);
            return;
        }
        if(request==FONT&&result!=RESULT_OK){pendingFontEdit=null;return;}
        if(result!=RESULT_OK||data==null||data.getData()==null){
            if(request==FONT)pendingFontEdit=null;
            return;
        }
        Uri uri=data.getData();
        final int flags=data.getFlags();
        if(request==WORD){
            convertWord(uri);return;
        }
        if(request==OPEN){
            openPdfUri(uri,flags);
        }else if(request==SAVE){
            task("正在导出 PDF…",()->{
                File f=editor.exportTemp();
                try(InputStream in=new FileInputStream(f);
                    OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("无法写入目标文件");
                    byte[] buffer=new byte[65536];int read;
                    while((read=in.read(buffer))!=-1)out.write(buffer,0,read);
                    out.flush();return true;
                }finally{f.delete();}
            },ok->{dirty=false;convertedDocument=false;rememberRecent(uri,name(uri),flags);
                setStatus("已导出 PDF 副本");Toast.makeText(this,"PDF 已保存",Toast.LENGTH_LONG).show();});
        }else if(request==FONT){
            PendingFontEdit pending=pendingFontEdit;pendingFontEdit=null;
            if(pending==null||!pending.dialog.isShowing())return;
            String filename=name(uri);
            task("正在读取完整字体…",()->readFullFont(uri,filename),bytes->{
                String value=TextBlockLayout.normalize(pending.input.getText().toString());
                if(value.trim().isEmpty()){
                    showInlineError(pending.input,pending.errorView,"请输入要替换的文字，或使用删除原文");
                    return;
                }
                clearInlineError(pending.input,pending.errorView);
                submitOriginalWithFont(pending,bytes,value);
            },error->{
                if(pending.dialog.isShowing()){
                    showInlineError(pending.input,pending.errorView,error.getMessage()==null?"字体文件读取失败":error.getMessage());
                }else showError(error);
            });
        }else if(request==IMAGE){
            task("正在读取图片…",()->decodeImage(uri),bitmap->{
                boolean wasImageEdit=tool==PdfCanvas.Tool.IMAGE_EDIT;
                releaseImage();pendingImage=bitmap;selectedImageId=null;
                tool=PdfCanvas.Tool.IMAGE;canvas.setTool(tool);setStatus(toolHelp());
                if(wasImageEdit)requestRender(false);
            });
        }
    }
    private Bitmap decodeImage(Uri uri)throws IOException{
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
        try(InputStream in=getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,options);}
        if(options.outWidth<=0||options.outHeight<=0)throw new IOException("无法识别图片");
        int sample=1;while(Math.max(options.outWidth,options.outHeight)/sample>1800)sample*=2;
        options.inSampleSize=sample;options.inJustDecodeBounds=false;
        try(InputStream in=getContentResolver().openInputStream(uri)){
            Bitmap b=BitmapFactory.decodeStream(in,null,options);
            if(b==null)throw new IOException("图片解码失败");return b;
        }
    }
    private void releaseImage(){if(pendingImage!=null){pendingImage.recycle();pendingImage=null;}}
    private void selectTool(PdfCanvas.Tool t){
        if(busy||count==0||(!editable&&t!=PdfCanvas.Tool.BROWSE))return;
        if(t==PdfCanvas.Tool.IMAGE){
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,IMAGE);return;
        }
        boolean wasImageEdit=tool==PdfCanvas.Tool.IMAGE_EDIT;
        if(tool==PdfCanvas.Tool.IMAGE)releaseImage();
        selectedImageId=null;tool=t;canvas.setTool(t);refresh();setStatus(toolHelp());
        if(t==PdfCanvas.Tool.ORIGINAL||wasImageEdit)requestRender(false);
    }
    private void mutate(String message,PdfEditor.Change change){
        if(busy||count==0||!editable)return;
        final int current=page;
        renderGate.invalidate();
        canvas.setPage(null,null,false);
        task(message,()->new State(editor,editor.change(current,change)),s->{
            if(s.page!=current)selectedImageId=null;
            applyState(s);dirty=true;refresh();requestRender(s.page!=current);
        });
    }
    private void history(boolean forward){
        if(busy||count==0)return;
        final int current=page;renderGate.invalidate();canvas.setPage(null,null,false);
        task(forward?"正在重做…":"正在撤销…",()->new State(editor,
            forward?editor.redo(current):editor.undo(current)),s->{
            if(s.page!=current)selectedImageId=null;
            applyState(s);dirty=true;refresh();requestRender(s.page!=current);
        });
    }
    private void pageManager(){
        if(count==0||busy||!editable)return;
        final int p=page;
        String[] items={"移动到指定页码","复制当前页","删除当前页","顺时针旋转 90°",
            "逆时针旋转 90°","裁剪当前页"};
        new AlertDialog.Builder(this).setTitle("管理第 "+(p+1)+" 页")
            .setItems(items,(d,w)->{
                switch(w){
                    case 0:numberDialog("移动页面","移动到 1–"+count+" 中的位置",p+1,n->{
                        if(n-1!=p)mutate("正在移动页面…",()->editor.move(p,n-1));
                    });break;
                    case 1:mutate("正在复制页面…",()->editor.duplicate(p));break;
                    case 2:
                        if(count<=1){Toast.makeText(this,"至少保留一页",Toast.LENGTH_SHORT).show();break;}
                        new AlertDialog.Builder(this).setTitle("删除第 "+(p+1)+" 页？")
                            .setMessage("删除后可使用撤销恢复。").setNegativeButton("取消",null)
                            .setPositiveButton("删除",(a,b)->mutate("正在删除页面…",()->editor.delete(p))).show();break;
                    case 3:mutate("正在旋转…",()->editor.rotate(p,90));break;
                    case 4:mutate("正在旋转…",()->editor.rotate(p,-90));break;
                    case 5:selectTool(PdfCanvas.Tool.CROP);break;
                }
            }).setNegativeButton("关闭",null).show();
    }
    private void styleDialog(){
        LinearLayout box=dialogBox();
        box.addView(text("颜色",13,MUTED,true),lp(-1,dp(30)));
        LinearLayout colors=row();
        int[] choices={0xff26354d,0xff2863e8,0xffdc4b4b,0xff17865b,0xffb87513,0xff000000};
        final int[] selected={color};
        for(int c:choices){
            TextView dot=action(c==color?"✓":"",c,Color.WHITE,0,()->{});
            dot.setContentDescription(String.format(java.util.Locale.ROOT,"颜色 #%06X",c&0xffffff));
            dot.setOnClickListener(v->{
                selected[0]=c;for(int j=0;j<colors.getChildCount();j++){
                    View child=colors.getChildAt(j);
                    if(child instanceof TextView)((TextView)child).setText(child==dot?"✓":"");
                }
            });
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(42),1);
            p.rightMargin=dp(4);colors.addView(dot,p);
        }
        box.addView(colors,lp(-1,-2));
        TextView widthLabel=text("线宽  "+stroke+" pt",13,MUTED,true);box.addView(widthLabel,lp(-1,dp(34)));
        boolean textMode=tool==PdfCanvas.Tool.TEXT;
        widthLabel.setVisibility(textMode?View.GONE:View.VISIBLE);
        SeekBar width=new SeekBar(this);width.setMax(19);width.setProgress(Math.round(stroke)-1);
        width.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int v,boolean user){widthLabel.setText("线宽  "+(v+1)+" pt");}
            public void onStartTrackingTouch(SeekBar b){} public void onStopTrackingTouch(SeekBar b){}
        });box.addView(width,lp(-1,-2));width.setVisibility(textMode?View.GONE:View.VISIBLE);
        new AlertDialog.Builder(this).setTitle("编辑样式").setView(box).setNegativeButton("取消",null)
            .setPositiveButton("应用",(d,w)->{
                color=selected[0];
                stroke=width.getProgress()+1;canvas.setInk(color,stroke);
            }).show();
    }
    @Override public void tap(float u,float v){
        if(busy||!canvas.hasPage()||!editable)return;
        if(tool==PdfCanvas.Tool.TEXT)textDialog(u,v,null);
        else if(tool==PdfCanvas.Tool.ORIGINAL){
            PdfEditor.TextRun chosen=canvas.textAt(u,v);
            if(chosen==null)Toast.makeText(this,"请点击蓝色原文框",Toast.LENGTH_SHORT).show();
            else textDialog(chosen.baselineX,chosen.baselineY,chosen);
        }else if(tool==PdfCanvas.Tool.IMAGE&&pendingImage!=null){
            float left=Math.min(u,.72f),top=Math.min(v,.72f);
            placeImage(new RectF(left,top,left+.28f,top+.28f));
        }else if(tool==PdfCanvas.Tool.INK){
            final int p=page,c=color;final float width=stroke;
            List<float[]> pts=Arrays.asList(new float[]{u,v},new float[]{Math.min(1,u+.001f),v});
            mutate("正在添加手写…",()->editor.shape(p,"ink",pts,c,width));
        }
    }
    @Override public void textMoved(PdfEditor.TextRun run,float dx,float dy){
        if(busy||!editable||tool!=PdfCanvas.Tool.ORIGINAL||!canvas.hasPage())return;
        final int p=page;
        mutate("正在移动原文…",()->editor.moveText(p,run,dx,dy));
    }
    private void textDialog(float u,float v,PdfEditor.TextRun original){
        if(original!=null){originalTextDialog(original);return;}
        LinearLayout box=dialogBox();
        EditText input=new EditText(this);input.setHint("输入文字");
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(4);input.setMaxLines(8);
        box.addView(input,lp(-1,-2));
        box.addView(text("字号（pt）",13,MUTED,false),lp(-1,dp(30)));
        EditText size=new EditText(this);size.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        size.setSingleLine(true);size.setText(String.valueOf(textSize));
        box.addView(size,lp(-1,-2));
        AlertDialog dialog=new AlertDialog.Builder(this)
            .setTitle("添加文字").setView(box).setNegativeButton("取消",null)
            .setPositiveButton("添加",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{
            float font;
            try{font=Float.parseFloat(size.getText().toString());}
            catch(NumberFormatException e){size.setError("请输入字号");return;}
            if(!Float.isFinite(font)||font<4||font>144){size.setError("字号范围 4–144");return;}
            String value=input.getText().toString();
            if(value.trim().isEmpty()){input.setError("请输入文字");return;}
            if(value.length()>1000){input.setError("每次最多 1000 个字符");return;}
            final int p=page,c=color;textSize=font;dialog.dismiss();
            mutate("正在添加文字…",()->editor.text(p,u,v,value,font,c));
        }));dialog.show();
    }
    private void originalTextDialog(PdfEditor.TextRun original){
        LinearLayout box=dialogBox();
        String styleNote=original.style!=null?
            "原字体："+original.style.fontName+
                (original.style.colorVerified?
                    "\n已读取原文颜色 "+String.format(java.util.Locale.ROOT,"#%06X",original.color&0xffffff)+
                    "（RGB 预览）；保留原色彩空间、色值及透明度。":
                    "\n此文字由 V1.8 或更早版本替换，原颜色可能已丢失。建议从未修改的 PDF 重新编辑。")+
                (original.style.embedded?"":"\n原 PDF 未嵌入该字体，不同阅读器的显示可能不同。"):
            original.legacyStyle?"旧版已替换文字：原字体数据已丢失，沿用旧版绘制方式。":
                "此段字体或绘制样式无法完整识别，保真替换可能不可用。";
        TextView note=text(styleNote,13,MUTED,false);
        note.setPadding(0,0,0,dp(8));box.addView(note,lp(-1,-2));
        EditText input=new EditText(this);
        input.setSingleLine(false);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION);
        input.setHorizontallyScrolling(false);input.setGravity(Gravity.TOP|Gravity.START);
        input.setTextSize(16);input.setMinLines(3);input.setMaxLines(8);
        input.setText(original.text);input.setSelection(input.length());
        box.addView(input,lp(-1,-2));
        TextView errorView=inlineError();
        LinearLayout.LayoutParams errorParams=lp(-1,-2);errorParams.topMargin=dp(8);
        box.addView(errorView,errorParams);
        input.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){
                clearInlineError(input,errorView);
            }
            @Override public void afterTextChanged(Editable s){}
        });
        final AlertDialog[] dialogRef=new AlertDialog[1];
        final TextView[] fontButtonRef=new TextView[1];
        TextView fontButton=action("导入完整字体（TTF）",PALE,BLUE,0,
            ()->chooseOriginalFont(dialogRef[0],input,original,fontButtonRef[0],errorView));
        fontButtonRef[0]=fontButton;
        fontButton.setEnabled(original.style!=null&&!original.legacyStyle);
        LinearLayout.LayoutParams fontParams=lp(-1,dp(42));fontParams.topMargin=dp(6);
        box.addView(fontButton,fontParams);
        TextView online=action("在线查找 / 下载字体",BLUE,PAPER,0,()->
            chooseOnlineFont(new PendingFontEdit(dialogRef[0],input,original,fontButton,errorView)));
        online.setEnabled(original.style!=null&&!original.legacyStyle);
        LinearLayout.LayoutParams onlineParams=lp(-1,dp(42));onlineParams.topMargin=dp(6);
        box.addView(online,onlineParams);
        TextView newline=action("↵ 插入换行",PALE,BLUE,0,()->{
            if(!input.isEnabled())return;
            int a=Math.max(0,input.getSelectionStart()),b=Math.max(0,input.getSelectionEnd());
            input.getText().replace(Math.min(a,b),Math.max(a,b),"\n");
            input.setSelection(Math.min(a,b)+1);input.requestFocus();
        });
        LinearLayout.LayoutParams newlineParams=lp(-1,dp(42));newlineParams.topMargin=dp(6);
        box.addView(newline,newlineParams);
        TextView hint=text("回车可换行。若新增字符不在 PDF 内嵌的字体子集中，请导入同名完整 TTF；字体会嵌入 PDF，文件可能增大。",12,MUTED,false);
        hint.setPadding(0,dp(6),0,0);box.addView(hint,lp(-1,-2));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);
        scroll.addView(box,new ScrollView.LayoutParams(-1,-2));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("修改原文").setView(scroll)
            .setNeutralButton("删除原文",null).setNegativeButton("取消",null)
            .setPositiveButton("替换",null).create();
        dialog.setOnShowListener(d->{
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(w->
                submitOriginal(dialog,input,original,fontButton,errorView,""));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{
                String value=TextBlockLayout.normalize(input.getText().toString());
                if(value.equals(original.text)){dialog.dismiss();return;}
                if(value.trim().isEmpty()){input.setError("请输入文字，或使用删除原文");return;}
                if(value.length()>1000){input.setError("每次最多 1000 个字符");return;}
                if(value.split("\\n",-1).length>TextBlockLayout.MAX_LINES){
                    input.setError("每次最多 80 行文字");return;
                }
                submitOriginal(dialog,input,original,fontButton,errorView,value);
            });
        });
        dialogRef[0]=dialog;
        dialog.show();
        if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
    private void lockOriginalDialog(AlertDialog dialog,EditText input,TextView fontButton,boolean locked){
        input.setEnabled(!locked);fontButton.setEnabled(!locked);dialog.setCancelable(!locked);
        dialog.setCanceledOnTouchOutside(!locked);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!locked);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!locked);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(!locked);
    }
    private void chooseOriginalFont(AlertDialog dialog,EditText input,PdfEditor.TextRun original,
                                    TextView fontButton,TextView errorView){
        if(dialog==null||!dialog.isShowing()||busy||original.style==null){
            showInlineError(input,errorView,"当前文字没有可导入的原字体信息");
            return;
        }
        clearInlineError(input,errorView);
        pendingFontEdit=new PendingFontEdit(dialog,input,original,fontButton,errorView);
        Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.setType("*/*");
        picker.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{
            "font/ttf","application/x-font-ttf","application/octet-stream"});
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(picker,FONT);
    }
    private byte[] readFullFont(Uri uri,String filename)throws IOException{
        String lower=filename==null?"":filename.toLowerCase(Locale.ROOT);
        String mime=getContentResolver().getType(uri);
        if(!lower.endsWith(".ttf")&&!"font/ttf".equals(mime)&&
            !"application/x-font-ttf".equals(mime)&&!"application/octet-stream".equals(mime))
            throw new IOException("请选择完整的 TrueType .ttf 字体文件；当前不支持 CFF/OTF 字体。");
        try(InputStream in=getContentResolver().openInputStream(uri);
            ByteArrayOutputStream out=new ByteArrayOutputStream()){
            if(in==null)throw new IOException("无法读取字体文件");
            byte[] buffer=new byte[32768];int n,total=0;
            while((n=in.read(buffer))!=-1){
                total+=n;
                if(total>64*1024*1024)throw new IOException("字体文件超过 64 MB，请选择较小的 TTF 文件");
                out.write(buffer,0,n);
            }
            if(total<1024)throw new IOException("字体文件太小或为空");
            return out.toByteArray();
        }
    }
    private void chooseOnlineFont(PendingFontEdit pending){
        if(busy||pending.dialog==null||!pending.dialog.isShowing()||pending.original.style==null||!pending.input.isEnabled())return;
        String name=OriginalFontStyle.normalizedPostScriptName(pending.original.style.fontName);
        String weight=OnlineFontSource.weight(name);
        boolean supported=OnlineFontSource.supports(name)&&weight!=null;
        String message="原字体："+name+"\\n暂无已核实的同款静态 TTF 直链。";
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("在线字体")
            .setMessage(message+(supported?"\\n推荐 Noto Sans SC "+weight+"（OFL 开源字体，来自 NanGuo-Fonts 公开仓库的基础字体文件）。相似但不完全相同，可能改变字宽和外观。":"\\n暂无可靠的同字重推荐，请从官网获取或本地导入。"))
            .setNegativeButton("返回",null)
            .setNeutralButton("字体官网",(x,y)->{
                String url=name.toLowerCase(Locale.ROOT).contains("alibaba")||name.toLowerCase(Locale.ROOT).contains("puhui")?
                    OnlineFontSource.ALIBABA:OnlineFontSource.NOTO;
                try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(ActivityNotFoundException ex){showInlineError(pending.input,pending.errorView,"没有可用浏览器");}
            });
        if(supported)b.setPositiveButton("下载推荐字体",(x,y)->downloadSimilar(pending,weight));
        b.show();
    }
    private OnlineFontSource.Download activeFontDownload;
    private void downloadSimilar(PendingFontEdit pending,String weight){
        if(busy||activeFontDownload!=null||!pending.dialog.isShowing())return;
        final String value=TextBlockLayout.normalize(pending.input.getText().toString());
        if(value.trim().isEmpty()||value.length()>1000){showInlineError(pending.input,pending.errorView,"请输入 1–1000 个字符");return;}
        clearInlineError(pending.input,pending.errorView);
        final OnlineFontSource.Download download=new OnlineFontSource.Download();
        activeFontDownload=download;
        final File cache=new File(getFilesDir(),"online-fonts-v115");
        ProgressDialog progress=new ProgressDialog(this);
        progress.setTitle("下载 Noto Sans SC "+weight);
        progress.setMessage("正在获取字体…");
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setMax(100);progress.setCancelable(false);
        progress.setButton(DialogInterface.BUTTON_NEGATIVE,"取消",(x,y)->download.cancel());
        progress.show();
        task("正在下载字体…",()->download.fetch(cache,weight,pct->runOnUiThread(()->{
            if(!destroyed&&progress.isShowing())progress.setProgress(pct);
        })),bytes->{
            activeFontDownload=null;progress.dismiss();
            if(download.cancelled||!pending.dialog.isShowing())return;
            new AlertDialog.Builder(this).setTitle("确认使用相似字体")
                .setMessage("将用 Noto Sans SC "+weight+" 替换当前整段文字的字体。保留原字号、颜色和位置，但字形及字距可能不同。")
                .setNegativeButton("取消",null)
                .setPositiveButton("确认替换",(x,y)->submitDownloadedFont(pending,bytes,value,weight,cache)).show();
        },error->{
            activeFontDownload=null;progress.dismiss();
            if(!download.cancelled&&pending.dialog.isShowing())showInlineError(pending.input,pending.errorView,error.getMessage()==null?"下载失败":error.getMessage());
        });
    }
    private void submitDownloadedFont(PendingFontEdit pending,byte[] bytes,String value,String weight,File cache){
        if(busy||!pending.dialog.isShowing()||!editable)return;
        final int p=page;
        lockOriginalDialog(pending.dialog,pending.input,pending.fontButton,true);
        renderGate.invalidate();
        task("正在验证并嵌入推荐字体…",()->{
            State state=new State(editor,editor.change(p,()->editor.replaceWithDownloadedFont(p,pending.original,value,bytes,!OriginalFontStyle.normalizedPostScriptName(pending.original.style.fontName).equals("NotoSansSC-"+weight))));
            try{OnlineFontSource.save(cache,weight,bytes);}catch(IOException ignored){}
            return state;
        },state->{pending.dialog.dismiss();applyState(state);dirty=true;refresh();requestRender(state.page!=p);},
        error->{if(pending.dialog.isShowing()){
            lockOriginalDialog(pending.dialog,pending.input,pending.fontButton,false);
            new File(cache,"NotoSansSC-"+weight+".ttf").delete();
            showInlineError(pending.input,pending.errorView,error.getMessage()==null?"推荐字体导入失败":error.getMessage());
        }else showError(error);});
    }
    private void submitOriginalWithFont(PendingFontEdit pending,byte[] fontBytes,String value){
        if(pending==null||!pending.dialog.isShowing()||busy||count==0||!editable)return;
        final int p=page;
        lockOriginalDialog(pending.dialog,pending.input,pending.fontButton,true);
        renderGate.invalidate();
        task("正在嵌入完整字体并替换文字…",
            ()->new State(editor,editor.change(p,()->editor.replaceWithFullFont(
                p,pending.original,value,fontBytes))),
            state->{
                pending.dialog.dismiss();applyState(state);dirty=true;refresh();
                requestRender(state.page!=p);
            },error->{
                if(!pending.dialog.isShowing()){showError(error);return;}
                lockOriginalDialog(pending.dialog,pending.input,pending.fontButton,false);
                showInlineError(pending.input,pending.errorView,error.getMessage()==null?"字体导入失败":error.getMessage());
            });
    }
    private void submitOriginal(AlertDialog dialog,EditText input,PdfEditor.TextRun original,
                                 TextView fontButton,TextView errorView,String value){
        if(busy||count==0||!editable)return;
        final int p=page,c=original.color;
        clearInlineError(input,errorView);lockOriginalDialog(dialog,input,fontButton,true);
        renderGate.invalidate();
        // Keep the dialog and typed text until the worker confirms the edit.
        // On a width error the user can shorten the text without typing it again.
        task(value.isEmpty()?"正在删除原文…":"正在替换原文…",
            ()->new State(editor,editor.change(p,()->editor.replace(p,original,value,c))),
            state->{
                dialog.dismiss();applyState(state);dirty=true;refresh();requestRender(state.page!=p);
            },error->{
                if(!dialog.isShowing()||count==0||!editable){
                    dialog.dismiss();showError(error);return;
                }
                lockOriginalDialog(dialog,input,fontButton,false);
                if(error instanceof IOException&&error.getMessage()!=null)
                    showInlineError(input,errorView,error.getMessage());
                else showError(error);
            });
    }
    @Override public void gesture(PdfCanvas.Tool t,List<float[]> pts){
        if(busy||!editable||!canvas.hasPage()||pts.size()<2)return;
        float[] a=pts.get(0),b=pts.get(pts.size()-1);
        RectF r=new RectF(Math.min(a[0],b[0]),Math.min(a[1],b[1]),
            Math.max(a[0],b[0]),Math.max(a[1],b[1]));
        final int p=page,c=color;final float width=stroke;
        if(t==PdfCanvas.Tool.CROP){
            if(r.width()<.025f||r.height()<.025f)return;
            new AlertDialog.Builder(this).setTitle("裁剪当前页？")
                .setMessage("保留选中区域。裁剪修改 CropBox，不是安全删除。")
                .setNegativeButton("取消",null).setPositiveButton("裁剪",(d,w)->
                    mutate("正在裁剪…",()->editor.crop(p,r))).show();
        }else if(t==PdfCanvas.Tool.IMAGE){
            if(r.width()>.01f&&r.height()>.01f)placeImage(r);
        }else if(t==PdfCanvas.Tool.RECT||t==PdfCanvas.Tool.LINE||t==PdfCanvas.Tool.INK){
            String kind=t==PdfCanvas.Tool.RECT?"rect":t==PdfCanvas.Tool.LINE?"line":"ink";
            mutate("正在添加内容…",()->editor.shape(p,kind,pts,c,width));
        }
    }
    private void chooseExistingImage(){
        if(busy||count==0||!editable)return;
        if(tool==PdfCanvas.Tool.IMAGE_EDIT){
            toolsExpanded=false;refresh();return;
        }
        releaseImage();selectedImageId=null;
        tool=PdfCanvas.Tool.IMAGE_EDIT;toolsExpanded=false;
        canvas.setTool(tool);refresh();requestRender(false);
    }
    private void finishImageEditing(){
        if(busy||tool!=PdfCanvas.Tool.IMAGE_EDIT)return;
        selectedImageId=null;tool=PdfCanvas.Tool.BROWSE;
        canvas.setTool(tool);refresh();requestRender(false);
    }
    @Override public void imageSelected(String id){
        if(busy||!editable||!canvas.hasPage())return;
        if(tool==PdfCanvas.Tool.BROWSE&&id!=null){
            tool=PdfCanvas.Tool.IMAGE_EDIT;toolsExpanded=false;canvas.setTool(tool);
        }else if(tool!=PdfCanvas.Tool.IMAGE_EDIT)return;
        if(Objects.equals(id,selectedImageId))return;
        selectedImageId=id;refresh();requestRender(false);
    }
    @Override public void imageChanged(String id,RectF area,float angle){
        if(busy||!editable||tool!=PdfCanvas.Tool.IMAGE_EDIT||!canvas.hasPage()||
            !Objects.equals(id,selectedImageId))return;
        final int p=page;final RectF target=new RectF(area);
        // The background already excludes this stamp. Keep the moved image visible
        // while the serial worker saves one undoable transaction.
        canvas.updateSelectedImage(id,target,angle);
        task("正在保存图片调整…",()->new State(editor,
            editor.change(p,()->editor.editImage(p,id,target,angle,false))),state->{
            applyState(state);dirty=true;setStatus(toolHelp());
        });
    }
    private void deleteSelectedImage(){
        if(busy||selectedImageId==null||!canvas.hasPage()||tool!=PdfCanvas.Tool.IMAGE_EDIT)return;
        final String id=selectedImageId;final int p=page;
        selectedImageId=null;
        mutate("正在删除图片…",()->editor.editImage(p,id,new RectF(),0,true));
    }
    private void placeImage(RectF r){
        if(pendingImage==null)return;
        final Bitmap b=pendingImage;final int p=page;
        // Keep the selected bitmap until the serial worker has finished with it.
        pendingImage=null;tool=PdfCanvas.Tool.IMAGE_EDIT;toolsExpanded=false;
        final String id=UUID.randomUUID().toString();selectedImageId=id;canvas.setTool(tool);
        mutate("正在插入图片…",()->{
            try{return editor.image(p,b,r,id);}finally{b.recycle();}
        });
    }
    @Override public void onBackPressed(){
        if(busy){
            if(activeConversion!=null)cancelConversion();
            else Toast.makeText(this,"请等待当前操作完成",Toast.LENGTH_SHORT).show();
            return;
        }
        if(!homeVisible&&tool==PdfCanvas.Tool.IMAGE_EDIT){finishImageEditing();return;}
        if(!homeVisible&&count>0){showHome();return;}
        if(dirty)new AlertDialog.Builder(this).setTitle("退出 PaperFlow？").setMessage("当前文档尚未导出。")
            .setNegativeButton("继续使用",null).setPositiveButton("退出",(d,w)->finish()).show();
        else super.onBackPressed();
    }
    @Override protected void onDestroy(){
        destroyed=true;if(activeConversion!=null)activeConversion.cancel();thumbnailWorker.shutdownNow();imageDrafts.clear();if(imageDialog!=null)imageDialog.dismiss();if(activeFontDownload!=null)activeFontDownload.cancel();renderGate.invalidate();releaseImage();
        if(canvas!=null)canvas.setPage(null,null);
        if(editor!=null)worker.execute(()->{try{editor.close();}catch(IOException ignored){}});
        worker.shutdown();
        super.onDestroy();
    }
}
