package org.suixing.pocket;
import java.util.*;
import org.commonmark.node.*;
import org.commonmark.ext.gfm.tables.*;
class ReadingTest {
 static List<Node> nodes=new ArrayList<>();
 static void walk(Node n){nodes.add(n);for(Node x=n.getFirstChild();x!=null;x=x.getNext())walk(x);}
 static long count(Class<?> c){return nodes.stream().filter(c::isInstance).count();}
 static void parse(String input){nodes.clear();walk(Reading.parse(input));}
 static void check(){
   parse("### 修改后的海报\n\n**重点** 与 `x_i` &amp; [作业](D:/课程/样稿.docx)\n\n- 一\n- 二\n\n1. 甲\n2. 乙\n\n|项目|值|\n|---|---:|\n|均值|$\\bar{x}$|");
   assert count(Heading.class)==1 && count(StrongEmphasis.class)==1 && count(Code.class)==1;
   assert count(Link.class)==1 && count(ListItem.class)==4 && count(TableCell.class)==4 && count(Reading.MathNode.class)==1;
   parse("均值 \\(\\frac{1}{n}\\sum_{i=1}^{n}x_i\\) **$X_i$**\n\n\\[\n\\begin{pmatrix}1&2\\\\3&4\\end{pmatrix}\n\\]\n\n$$x^2$$\n\n`$a$`\n\n```python\nprint('$ignore$')\n```");
   assert count(Reading.MathNode.class)==4 && count(FencedCodeBlock.class)==1 && count(Code.class)==1;
   assert nodes.stream().filter(x->x instanceof Reading.MathNode && ((Reading.MathNode)x).display).count()==2;
   assert nodes.stream().anyMatch(x-> x instanceof Reading.MathNode && ((Reading.MathNode)x).tex.contains("2\\\\3"));
   parse("费用 $5 和 $10，\\$a$，未完成 \\(x + y");assert count(Reading.MathNode.class)==0;
   parse("$a$ 和 $b$ 与 $x_{i}^2$\n\n> 估计量 \\(\\hat{\\beta}\\)");assert count(Reading.MathNode.class)==4;
   assert Reading.allowed("\\frac{1}{n} \\sum_{i=1}^n x_i") && Reading.allowed("\\begin{aligned}a&=1\\\\b&=2\\end{aligned}");
   assert !Reading.allowed("\\includegraphics{file}") && !Reading.allowed("\\newcommand{\\abc}{x}") && !Reading.allowed("{".repeat(60));
   assert !Reading.allowed("\\begin{array}{x}1\\end{array}") && !Reading.allowed("\\begin{array}{ccccccccc}1\\end{array}");
   parse("\\[\n\\left.\n\\begin{array}{c}\n模型误差\\\\\n初始误差\n\\end{array}\n\\right\\}\n\\rightarrow 转向误差\n\\rightarrow 跟踪精度\n\\]");
   assert count(Reading.MathNode.class)==1;
   String tex=((Reading.MathNode)nodes.stream().filter(Reading.MathNode.class::isInstance).findFirst().get()).tex;
   Reading.Diagram d=Reading.group(tex);assert d!=null&&d.left[1].equals("初始误差")&&d.right[1].equals("跟踪精度");
   assert Reading.group(tex.replace("模型误差","\\text{模型误差}"))!=null;
   assert Reading.group(tex.replace("模型误差","\\unknown{模型误差}"))==null && Reading.group(tex.replace("{c}","{cc}"))==null;
   String diagram="初始误差 ──┐\n          │\n执行误差 ─────┤\n    ├──→ 跟踪误差\n定位误差 ──┘";
   d=Reading.branches(diagram,"text");assert d!=null && d.output==3 && d.left[2].equals("执行误差") && d.right[0].equals("跟踪误差");
   assert Reading.branches(diagram,"python")==null && Reading.branches(diagram+"\nextra","")==null;
   // Mixed lectures used to exceed the single 300-block budget, losing every table and formula.
   String table="|条件|统计量|\n|---|---|\n"+"|已知|\\(\\displaystyle u=\\frac{\\bar X-\\mu_0}{\\sigma/\\sqrt n}\\)|\n".repeat(8)+"\n";
   parse("## 例题\n\n".repeat(28)+"推导\n\n".repeat(155)+"\\[x^2\\]\n\n".repeat(61)+table.repeat(5));
   assert count(TableBlock.class)==5 && count(TableCell.class)==90 && count(Reading.MathNode.class)==101;
   assert count(Reading.LiteralBlock.class)==0;
   String large="|A|B|\n|---|---|\n"+"|1|2|\n".repeat(120);
   parse(("## 标题\n\n"+large+"\n\\[x^2\\]\n\n"+table).replace("\n","\r\n"));
   assert count(Reading.LiteralBlock.class)==1 && count(Heading.class)==1 && count(TableBlock.class)==1 && count(Reading.MathNode.class)==9;
   assert nodes.stream().anyMatch(n->n instanceof Reading.LiteralBlock && ((Reading.LiteralBlock)n).value.toString().equals(large.trim()));
   parse("段落\n\n".repeat(320));assert count(Paragraph.class)==300 && count(Reading.LiteralBlock.class)==1;
   String fraction="\\boxed{\n\\frac{\\text{样本估计值}-\\text{原假设规定的值}}\n{\\text{标准误}}\n}";
   String interval="\\boxed{\\text{样本估计值}\\pm\\text{临界值}\\times\\text{标准误}}";
   parse("\\[\n"+fraction+"\n\\]\n\n"+table+"\n\\[\n"+interval+"\n\\]");
   assert count(Reading.MathNode.class)==10 && count(TableBlock.class)==1;
   Reading.LabelEquation f=Reading.labels(fraction),ci=Reading.labels(interval);
   assert f!=null && f.boxed && f.top.equals("样本估计值 − 原假设规定的值") && f.bottom.equals("标准误");
   assert ci!=null && ci.boxed && ci.top.equals("样本估计值 ± 临界值 × 标准误") && ci.bottom==null;
   assert Reading.labels(fraction+"x")==null && Reading.labels(interval.replace("\\times","\\bad"))==null;
   assert Reading.labels("\\frac{\\text{分子}}{x}")==null && Reading.labels("\\text{a}+")==null;
   assert Reading.labels("\\frac{\\text{分子}}{\\text{分母}}").bottom.equals("分母");
   assert Reading.web("https://example.org/p?q=2") && !Reading.web("javascript:alert(1)") && !Reading.web("file:///tmp/x") && !Reading.web("https://fake@example.org/") && !Reading.web("intent://example.org");
   assert Reading.local("D:/课程/样稿.docx") && !Reading.local("javascript:/no");
   int[] portrait=Reading.fit(720,1000,800,1200);assert portrait[0]==666 && portrait[1]==1000;
   int[] wide=Reading.fit(720,1000,1600,900);assert wide[0]==720 && wide[1]==405;
   assert Reading.colors("def f(x): # 解释\n    return 'a' + 12", "python").size()>=5;
   System.out.println("PASS: Markdown, formulas, literal code, links, tables, highlighting, image fit");
 }
}
