package org.suixing.pocket;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.text.*;
import android.text.method.LinkMovementMethod;
import android.text.style.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.lang.ref.WeakReference;
import org.commonmark.node.*;
import org.commonmark.ext.gfm.tables.*;
import ru.noties.jlatexmath.*;

/** Native views only. No HTML interpreter, file resolution or automatic URL fetches. */
final class ReaderViews {
    final Main a;
    final LruCache<String, Node> docs=new LruCache<String, Node>(112000){
        protected int sizeOf(String key,Node n){return Math.max(1200,key.length());}
    };
    final LruCache<String,Bitmap> formulas=new LruCache<String,Bitmap>(4096){
        protected int sizeOf(String key,Bitmap b){return 1+b.getByteCount()/1024;}
    };
    final LruCache<String,Boolean> unavailable=new LruCache<>(128);
    // The font registry in the math library is process-wide. Serialize all access.
    static final ExecutorService typesetter=Executors.newSingleThreadExecutor();
    final Map<String,List<WeakReference<TextView>>> pending=new HashMap<>();
    ReaderViews(Main main){a=main;JLatexMathAndroid.init(main);}
    void clear(){docs.evictAll();formulas.evictAll();unavailable.evictAll();pending.clear();}
    void preview(){
        Dialog dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar);
        if(!a.prefs.getBoolean("screens",true))dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout page=a.box(true);page.setBackgroundColor(a.bg);a.pad(page,16,12);
        LinearLayout header=a.box(false);header.addView(a.text("排版预览",19,a.ink,true),a.lp(0,-2,1));
        TextView close=a.action("完成","关闭预览",dialog::dismiss);close.setTextColor(a.blue);header.addView(close);
        page.addView(header,-1,-2);a.rule(page);
        ScrollView scroller=new ScrollView(a);LinearLayout sample=a.box(true);a.pad(sample,1,12);
        sample.addView(a.text("本地示例 · 不发送消息，不调用模型",13,a.dim,false));
        render(sample,"## 统计示例 · 样本方差\n\n给定样本 **2、4、6**，均值为 \\(\\bar{x}=4\\)。\n\n"+
            "\\[\ns^2=\\frac{1}{n-1}\\sum_{i=1}^{n}(x_i-\\bar{x})^2=4\n\\]\n\n"+
            "| 样本 | 观测值 | 与均值之差 | 离差平方 |\n|:---|---:|---:|---:|\n| 1 | 2 | −2 | 4 |\n| 2 | 4 | 0 | 0 |\n| 3 | 6 | 2 | 4 |\n\n"+
            "### 检验统计量与置信区间\n\n"+
            "\\[\n\\boxed{\n\\frac{\\text{样本估计值}-\\text{原假设规定的值}}\n{\\text{标准误}}\n}\n\\]\n\n"+
            "| 条件 | 统计量 |\n|---|---|\n| \\(\\sigma\\) 已知 | \\(\\displaystyle u=\\frac{\\bar X-\\mu_0}{\\sigma/\\sqrt n}\\) |\n\n"+
            "\\[\\boxed{\\text{样本估计值}\\pm\\text{临界值}\\times\\text{标准误}}\\]\n\n"+
            "### 用 Python 验算\n\n1. 调用 `variance` 计算样本方差。\n2. 长按正文可复制或分享，代码可以单独复制。\n\n"+
            "```python\nfrom statistics import variance\nvalues = [2, 4, 6]\nprint(variance(values))  # 结果为 4\n```\n\n"+
            "### 示例项目 · 矩阵\n\n$$A=\\begin{pmatrix}2&1\\\\1&3\\end{pmatrix},\\quad \\det A=5$$");
        scroller.addView(sample,-1,-2);page.addView(scroller,a.lp(-1,0,1));dialog.setContentView(page);dialog.show();
    }
    void copy(String value){
        if(value.length()>200000){a.toast("内容太长，请选择部分文字");return;}
        try{a.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("随行",value));
            if(android.os.Build.VERSION.SDK_INT<33)a.toast("已复制");}
        catch(RuntimeException e){a.toast("复制失败");}
    }
    void actions(View view,String raw){
        view.setOnLongClickListener(v->{
            new AlertDialog.Builder(a).setItems(new String[]{"复制整条消息","选择文字","分享消息"},(dialog,i)->{
                if(i==0)copy(raw);
                else if(i==1){
                    ScrollView scroll=new ScrollView(a);TextView t=a.text(raw,16,a.ink,false);
                    t.setTextIsSelectable(true);t.setLineSpacing(a.dp(3),1);a.pad(t,20,16);
                    scroll.setBackgroundColor(a.bg);scroll.addView(t,-1,-2);
                    new AlertDialog.Builder(a).setView(scroll).setPositiveButton("完成",null).show();
                }else if(raw.length()>100000)a.toast("内容太长，请选择部分文字");
                else try{a.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT,raw),"分享消息"));}catch(RuntimeException e){a.toast("未找到分享应用");}
            }).show();return true;
        });
    }
    void link(String url){
        boolean web=Reading.web(url);if(!web&&!Reading.local(url))return;
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(web?"打开外部链接？":"电脑上的文件")
            .setMessage(web?url:url+"\n\n暂不支持手机下载，可以复制电脑路径。")
            .setNegativeButton("取消",null).setNeutralButton(web?"复制链接":"复制路径",(d,i)->copy(url));
        if(web)b.setPositiveButton("打开",(d,i)->{
            try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));}
            catch(RuntimeException e){a.toast("无法打开此链接");}
        });b.show();
    }
    void render(LinearLayout outer,String raw){
        LinearLayout body=a.box(true);
        try{
            Node doc=docs.get(raw);if(doc==null){doc=Reading.parse(raw);docs.put(raw,doc);}
            String[] lines=null;
            for(Node n=doc.getFirstChild();n!=null;n=n.getNext()){
                int before=body.getChildCount();
                try{block(body,n,raw);}
                catch(RuntimeException|StackOverflowError|LinkageError error){
                    body.removeViews(before,body.getChildCount()-before);
                    if(lines==null)lines=raw.split("\\r\\n?|\\n",-1);
                    literal(body,Reading.sourceOf(n,lines),raw);
                }
            }
            if(body.getChildCount()==0)throw new IllegalArgumentException();
            outer.addView(body,-1,-2);
        }catch(RuntimeException|StackOverflowError|LinkageError ignored){plain(outer,raw);}
    }
    void plain(LinearLayout outer,String raw){
        literal(outer,raw,raw);
    }
    void literal(LinearLayout outer,String source,String raw){
        TextView text=a.text(source,16,a.ink,false);text.setLineSpacing(a.dp(3),1.08f);a.pad(text,2,3);
        actions(text,raw);outer.addView(text,-1,-2);
    }
    void blocks(LinearLayout body,Node parent,String raw){
        for(Node n=parent.getFirstChild();n!=null;n=n.getNext())block(body,n,raw);
    }
    void block(LinearLayout body,Node n,String raw){
        if(n instanceof Reading.LiteralBlock)literal(body,((Reading.LiteralBlock)n).value.toString(),raw);
        else if(n instanceof Paragraph || n instanceof Heading){
            int level=n instanceof Heading?((Heading)n).getLevel():0;
            int size=level==0?16:level==1?23:level==2?21:level==3?19:17;
            SpannableStringBuilder line=new SpannableStringBuilder();
            for(Node part=n.getFirstChild();part!=null;part=part.getNext()){
                if(part instanceof Reading.MathNode && ((Reading.MathNode)part).display){
                    paragraph(body,line,raw,size,level);line=new SpannableStringBuilder();
                    equation(body,(Reading.MathNode)part,raw);
                }else inline(line,part);
            }
            paragraph(body,line,raw,size,level);
        }else if(n instanceof ListBlock){
            Integer start=n instanceof OrderedList?((OrderedList)n).getMarkerStartNumber():null;
            int number=start==null?1:start;
            for(Node item=n.getFirstChild();item!=null;item=item.getNext()){
                LinearLayout row=a.box(false);row.setGravity(Gravity.TOP);
                TextView mark=a.text(n instanceof OrderedList?(number++)+".":"•",16,a.blue,true);
                mark.setMinWidth(a.dp(23));a.pad(mark,3,5);row.addView(mark);
                LinearLayout content=a.box(true);blocks(content,item,raw);row.addView(content,a.lp(0,-2,1));body.addView(row,-1,-2);
            }
        }else if(n instanceof BlockQuote){
            LinearLayout quote=a.box(true);quote.setBackground(a.shape(a.sub,10));a.pad(quote,12,4);blocks(quote,n,raw);add(body,quote);
        }else if(n instanceof FencedCodeBlock){
            FencedCodeBlock f=(FencedCodeBlock)n;String info=f.getInfo()==null?"":f.getInfo().trim().split("\\s+",2)[0];
            code(body,f.getLiteral(),info,raw);
        }else if(n instanceof IndentedCodeBlock)code(body,((IndentedCodeBlock)n).getLiteral(),"",raw);
        else if(n instanceof HtmlBlock)code(body,((HtmlBlock)n).getLiteral(),"html",raw);
        else if(n instanceof TableBlock)table(body,n,raw);
        else if(n instanceof ThematicBreak)a.rule(body);
    }
    void add(LinearLayout body,View v){LinearLayout.LayoutParams lp=a.lp(-1,-2,0);lp.setMargins(0,a.dp(5),0,a.dp(5));body.addView(v,lp);}
    void paragraph(LinearLayout body,SpannableStringBuilder line,String raw,int size,int level){
        while(line.length()>0 && line.charAt(line.length()-1)=='\n')line.delete(line.length()-1,line.length());
        if(line.length()==0)return;
        TextView t=a.text("",size,a.ink,level!=0);t.setLineSpacing(a.dp(3),1.07f);
        t.setPadding(a.dp(2),a.dp(level==0?5:11),a.dp(2),a.dp(5));
        bind(t,line,raw);body.addView(t,-1,-2);
    }
    static void span(SpannableStringBuilder out,Object style,int start){
        if(start<out.length())out.setSpan(style,start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    void inline(SpannableStringBuilder out,Node n){
        int start=out.length();
        if(n instanceof Text)out.append(((Text)n).getLiteral());
        else if(n instanceof HtmlInline)out.append(((HtmlInline)n).getLiteral());
        else if(n instanceof SoftLineBreak || n instanceof HardLineBreak){if(start>0)out.append('\n');}
        else if(n instanceof Code){
            out.append(((Code)n).getLiteral());span(out,new TypefaceSpan("monospace"),start);
            span(out,new RelativeSizeSpan(.94f),start);span(out,new BackgroundColorSpan(a.sub),start);
        }else if(n instanceof Reading.MathNode){
            Reading.MathNode m=(Reading.MathNode)n;out.append(m.original);
            if(Reading.allowed(m.tex))span(out,new Formula(m.tex,false),start);
        }else{
            for(Node c=n.getFirstChild();c!=null;c=c.getNext())inline(out,c);
            if(n instanceof StrongEmphasis)span(out,new StyleSpan(Typeface.BOLD),start);
            if(n instanceof Emphasis)span(out,new StyleSpan(Typeface.ITALIC),start);
            if(n instanceof Link || n instanceof Image){
                String url=n instanceof Link?((Link)n).getDestination():((Image)n).getDestination();
                if(start==out.length())out.append(n instanceof Image?"图片":url);
                if(Reading.local(url))out.append(" 〔电脑文件〕");
                if(Reading.web(url)||Reading.local(url))span(out,new ClickableSpan(){
                    public void onClick(View v){link(url);}
                },start);
            }
        }
    }
    void bind(TextView t,SpannableStringBuilder line,String raw){
        if(line.getSpans(0,line.length(),ClickableSpan.class).length>0){
            t.setLinkTextColor(a.blue);t.setMovementMethod(LinkMovementMethod.getInstance());
        }
        actions(t,raw);
        for(Formula f:line.getSpans(0,line.length(),Formula.class)){
            if(t.getContentDescription()==null)t.setContentDescription(line.toString());
            f.size=Math.max(12,Math.min(86,Math.round(t.getTextSize())));
            f.key=f.size+":"+f.tex;
            Bitmap cached=formulas.get(f.key);
            if(cached!=null)replace(line,f,cached);else if(unavailable.get(f.key)==null)request(t,f);
        }
        t.setText(line,TextView.BufferType.SPANNABLE);
    }
    void code(LinearLayout body,String source,String lang,String raw){
        String literal=source.endsWith("\n")?source.substring(0,source.length()-1):source;
        LinearLayout card=a.box(true);card.setBackground(a.shape(a.sub,14));
        LinearLayout bar=a.box(false);a.pad(bar,12,0);
        TextView label=a.text(lang.isEmpty()?"代码":lang,13,a.dim,true);label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(label,a.lp(0,-2,1));TextView copy=a.action("复制","复制代码",()->copy(literal));copy.setTextColor(a.blue);copy.setTextSize(14);bar.addView(copy);
        card.addView(bar,-1,-2);a.rule(card);
        Reading.Diagram diagram=Reading.branches(literal,lang);
        if(diagram!=null){
            label.setText("示意图");card.addView(scroll(new DiagramView(diagram,raw)),-1,-2);add(body,card);return;
        }
        TextView code=a.text("",14,a.ink,false);code.setTypeface(Typeface.MONOSPACE);code.setLineSpacing(a.dp(3),1);a.pad(code,14,12);
        int[] palette={a.tone(0xff76329e,0xffd6a8ff),a.tone(0xff126444,0xff95dbb0),a.tone(0xff90430a,0xffffbb88),a.dim};
        SpannableStringBuilder s=new SpannableStringBuilder(literal);
        for(int[] token:Reading.colors(literal,lang))s.setSpan(new ForegroundColorSpan(palette[token[2]]),token[0],token[1],Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        code.setText(s);actions(code,raw);card.addView(scroll(code),-1,-2);add(body,card);
    }
    HorizontalScrollView scroll(View child){
        HorizontalScrollView scroll=new HorizontalScrollView(a);scroll.setFillViewport(true);scroll.setHorizontalScrollBarEnabled(true);
        scroll.addView(child,-2,-2);return scroll;
    }
    void table(LinearLayout body,Node table,String raw){
        TableLayout grid=new TableLayout(a);grid.setStretchAllColumns(true);grid.setBackgroundColor(a.line);a.pad(grid,1,1);
        int number=0;
        for(Node group=table.getFirstChild();group!=null;group=group.getNext())for(Node row=group.getFirstChild();row!=null;row=row.getNext()){
            android.widget.TableRow tr=new android.widget.TableRow(a);
            for(Node cell=row.getFirstChild();cell!=null;cell=cell.getNext()){
                TableCell c=(TableCell)cell;TextView t=a.text("",15,a.ink,c.isHeader());a.pad(t,13,10);t.setMaxWidth(a.dp(280));
                t.setBackgroundColor(c.isHeader()?a.tint:number%2==1?a.bg:a.sub);
                t.setGravity(Gravity.CENTER_VERTICAL|(c.getAlignment()==TableCell.Alignment.RIGHT?Gravity.END:c.getAlignment()==TableCell.Alignment.CENTER?Gravity.CENTER_HORIZONTAL:Gravity.START));
                SpannableStringBuilder text=new SpannableStringBuilder();for(Node part=c.getFirstChild();part!=null;part=part.getNext())inline(text,part);
                bind(t,text,raw);android.widget.TableRow.LayoutParams lp=new android.widget.TableRow.LayoutParams(-2,-1);lp.rightMargin=1;lp.bottomMargin=1;tr.addView(t,lp);
            }
            grid.addView(tr);number++;
        }
        HorizontalScrollView holder=scroll(grid);holder.setBackground(a.shape(a.line,10));holder.setClipToOutline(true);add(body,holder);
    }
    static final class Formula {
        final String tex;final boolean display;int size;String key;
        Formula(String tex,boolean display){this.tex=tex;this.display=display;}
    }
    // Measure labels in the actual Android font. All connectors share one x coordinate.
    final class DiagramView extends View {
        final Reading.Diagram d;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();
        final float em,step,width,height,mid,joint,baseline;final String result;
        DiagramView(Reading.Diagram data,String raw){
            super(a);d=data;boolean group=d.output<0;
            em=a.text("",group?16:14,a.ink,false).getTextSize();p.setTextSize(em);p.setColor(a.ink);
            p.setStrokeWidth(Math.max(1,em*.075f));p.setStrokeCap(Paint.Cap.ROUND);
            baseline=-(p.ascent()+p.descent())/2;step=Math.max(em*(group?1.65f:1.28f),p.getFontSpacing());
            float longest=0;List<String> inputs=new ArrayList<>();
            for(String label:d.left)if(label!=null){longest=Math.max(longest,p.measureText(label));inputs.add(label);}
            result=TextUtils.join("  →  ",d.right);joint=longest+(group?1.15f:2.35f)*em;
            height=step*d.left.length+em;mid=group?height/2:em/2+step*(d.output+.5f);
            width=joint+em*2.75f+p.measureText(result);
            setContentDescription(TextUtils.join("、",inputs)+" → "+result);actions(this,raw);
        }
        protected void onMeasure(int ws,int hs){setMeasuredDimension(resolveSize((int)Math.ceil(width),ws),resolveSize((int)Math.ceil(height),hs));}
        protected void onDraw(Canvas c){
            float x=(getWidth()-width)/2,y=(step+em)/2;boolean group=d.output<0;
            c.translate(x,0);path.reset();p.setStyle(Paint.Style.FILL);
            for(String label:d.left){
                if(label!=null){
                    float w=p.measureText(label),left=.75f*em;
                    if(group)left+=(joint-.4f*em-left-w)*(d.align=='c'?.5f:d.align=='r'?1:0);
                    c.drawText(label,left,y+baseline,p);
                    if(!group){path.moveTo(left+w+.35f*em,y);path.lineTo(joint,y);}
                }
                y+=step;
            }
            c.drawText(result,joint+2*em,mid+baseline,p);
            if(group){
                float b=joint+.38f*em;
                for(int sign:new int[]{-1,1}){
                    float tip=mid+sign*(mid-.6f*em),r=sign*.42f*em;
                    path.moveTo(joint,tip);path.quadTo(b,tip,b,tip-r);path.lineTo(b,mid+r);path.quadTo(b,mid,joint+.76f*em,mid);
                }
            }else{path.moveTo(joint,(step+em)/2);path.lineTo(joint,height-(step+em)/2);}
            float tip=joint+1.68f*em;
            path.moveTo(joint+(group?.96f*em:0),mid);path.lineTo(tip,mid);
            path.moveTo(tip-.26f*em,mid-.22f*em);path.lineTo(tip,mid);path.lineTo(tip-.26f*em,mid+.22f*em);
            p.setStyle(Paint.Style.STROKE);c.drawPath(path,p);
        }
    }
    void equation(LinearLayout body,Reading.MathNode m,String raw){
        Reading.Diagram diagram=Reading.group(m.tex);
        if(diagram!=null){add(body,scroll(new DiagramView(diagram,raw)));return;}
        Reading.LabelEquation labels=Reading.labels(m.tex);
        if(labels!=null){labelEquation(body,labels,raw);return;}
        TextView t=a.text("",18,a.ink,false);a.pad(t,6,5);t.setGravity(Gravity.CENTER);
        SpannableStringBuilder line=new SpannableStringBuilder(m.original);
        if(Reading.allowed(m.tex))span(line,new Formula(m.tex,true),0);
        bind(t,line,raw);add(body,scroll(t));
    }
    void labelEquation(LinearLayout body,Reading.LabelEquation labels,String raw){
        LinearLayout frame=a.box(true);frame.setGravity(Gravity.CENTER_HORIZONTAL);
        if(labels.boxed){
            android.graphics.drawable.GradientDrawable border=a.shape(Color.TRANSPARENT,3);
            border.setStroke(Math.max(1,a.dp(1)),a.ink);frame.setBackground(border);
        }
        a.pad(frame,10,4);actions(frame,raw);
        TextView top=a.text(labels.top,16,a.ink,false);a.pad(top,3,5);frame.addView(top,-2,-2);
        if(labels.bottom!=null){
            View rule=new View(a);rule.setBackgroundColor(a.ink);frame.addView(rule,-1,Math.max(1,a.dp(1)));
            TextView bottom=a.text(labels.bottom,16,a.ink,false);a.pad(bottom,3,5);frame.addView(bottom,-2,-2);
        }
        LinearLayout center=a.box(true);center.setGravity(Gravity.CENTER_HORIZONTAL);a.pad(center,3,5);
        center.addView(frame,-2,-2);add(body,scroll(center));
    }
    void request(TextView t,Formula f){
        List<WeakReference<TextView>> wait=pending.get(f.key);
        if(wait!=null){wait.add(new WeakReference<>(t));return;}
        if(pending.size()>=128)return;
        final List<WeakReference<TextView>> views=new ArrayList<>();views.add(new WeakReference<>(t));pending.put(f.key,views);
        final int color=a.ink;
        typesetter.execute(()->{
            Bitmap rendered=null;
            try{
                JLatexMathDrawable d=JLatexMathDrawable.builder(f.tex).textSize(f.size).color(color).build();
                int w=d.getIntrinsicWidth(),h=d.getIntrinsicHeight();
                if(w>0 && h>0 && w<=6144 && h<=2048 && w*(long)h<=760000){
                    Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);d.draw(new Canvas(b));rendered=b;
                }
            }catch(RuntimeException|LinkageError|StackOverflowError|OutOfMemoryError ignored){/* keep original TeX */}
            final Bitmap result=rendered;
            a.ui.post(()->{
                if(!a.alive || pending.get(f.key)!=views)return;
                pending.remove(f.key);if(result==null){unavailable.put(f.key,true);return;}
                formulas.put(f.key,result);
                for(WeakReference<TextView> ref:views){
                    TextView view=ref.get();if(view==null || !(view.getText() instanceof Spanned))continue;
                    SpannableStringBuilder copy=new SpannableStringBuilder(view.getText());boolean changed=false;
                    for(Formula target:copy.getSpans(0,copy.length(),Formula.class))if(f.key.equals(target.key)){
                        replace(copy,target,result);changed=true;
                    }
                    if(changed){if(view.getRootView()==a.root.getRootView())a.keepEnd(view);view.setText(copy,TextView.BufferType.SPANNABLE);}
                }
            });
        });
    }
    void replace(SpannableStringBuilder s,Formula f,Bitmap bitmap){
        int from=s.getSpanStart(f),end=s.getSpanEnd(f);s.removeSpan(f);
        int max=Math.max(a.dp(160),a.root.getWidth()-a.dp(62));
        if(!f.display && bitmap.getWidth()>max*1.5f)return; // don't shrink long inline equations into illegibility
        float scale=f.display?1:Math.min(1f,(float)max/bitmap.getWidth());
        // A multiline TeX source would draw once per Android paragraph. Use one visual object.
        s.replace(from,end,"\ufffc");
        s.setSpan(new EquationSpan(bitmap,scale),from,from+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    static final class EquationSpan extends ReplacementSpan {
        final Bitmap pic;final int w,h;
        EquationSpan(Bitmap b,float scale){pic=b;w=Math.round(b.getWidth()*scale);h=Math.round(b.getHeight()*scale);}
        int middle(Paint paint){return Math.round((paint.ascent()+paint.descent())/2);}
        public int getSize(Paint paint,CharSequence text,int start,int end,Paint.FontMetricsInt fm){
            if(fm!=null){paint.getFontMetricsInt(fm);int y=middle(paint)-h/2;
                fm.ascent=Math.min(fm.ascent,y);fm.descent=Math.max(fm.descent,y+h);
                fm.top=Math.min(fm.top,fm.ascent);fm.bottom=Math.max(fm.bottom,fm.descent);}
            return w;
        }
        public void draw(Canvas canvas,CharSequence text,int start,int end,float x,int top,int y,int bottom,Paint paint){
            int dy=y+middle(paint)-h/2;canvas.drawBitmap(pic,null,new RectF(x,dy,x+w,dy+h),paint);
        }
    }
}
