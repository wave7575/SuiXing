package org.suixing.pocket;

import java.net.URI;
import java.util.*;
import java.util.regex.*;
import org.commonmark.node.*;
import org.commonmark.parser.*;
import org.commonmark.internal.InlineParserImpl;
import org.commonmark.ext.gfm.tables.*;

/** Pure Java presentation model. Original messages are never rewritten in the cache. */
final class Reading {
    static final class MathNode extends CustomNode {
        final String tex, original;
        final boolean display;
        MathNode(String value, int skip, boolean block) {
            original=value; tex=value.substring(skip,value.length()-skip).trim(); display=block;
        }
    }
    private static final Parser PARSER=Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS).extensions(Collections.singletonList(TablesExtension.create()))
        .inlineParserFactory(context -> {
            InlineParserImpl base=new InlineParserImpl(context);
            return (lines,block)-> {
                String s=lines.getContent();
                if(s.indexOf('$')<0 && s.indexOf("\\(")<0 && s.indexOf("\\[")<0){base.parse(lines,block);return;}
                // Shield TeX before CommonMark interprets underscores, brackets or backslashes.
                List<MathNode> math=new ArrayList<>();
                String masked=shield(s,math);
                if(math.isEmpty()){base.parse(lines,block);return;}
                SourceLines safe=SourceLines.empty();
                for(String line:masked.split("\n",-1))safe.addLine(SourceLine.of(line,null));
                base.parse(safe,block);
                expand(block,math,0);
            };
        }).build();
    static Node parse(String s){
        if(s.length()>48000)throw new IllegalArgumentException("Long message");
        // Limit expansion of sparse GFM tables (a short row is padded to the header width).
        int pipes=0,lines=1,max=0;
        for(int i=0;i<s.length();i++){
            if(s.charAt(i)=='\n'){pipes=0;lines++;}
            if(s.charAt(i)=='|')max=Math.max(max,++pipes);
        }
        if(lines>1000 || max*lines>16000)throw new IllegalArgumentException("Large table");
        Node root=PARSER.parse(s);Budget total=new Budget();String[] source=null;
        for(Node n=root.getFirstChild(),next;n!=null;n=next){
            next=n.getNext();Budget cost=new Budget();
            if(cost.measure(n,1) && total.take(cost))continue;
            // Preserve an oversized section verbatim without losing the rest of the reply.
            if(source==null)source=s.split("\\r\\n?|\\n",-1);
            String value=sourceOf(n,source);
            if(n.getPrevious() instanceof LiteralBlock){
                LiteralBlock prior=(LiteralBlock)n.getPrevious();prior.value.append("\n\n").append(value);
            }else n.insertBefore(new LiteralBlock(value));
            n.unlink();
        }
        return root;
    }
    static final class LiteralBlock extends CustomBlock {
        final StringBuilder value;
        LiteralBlock(String text){value=new StringBuilder(text);}
    }
    static String sourceOf(Node n,String[] lines){
        List<SourceSpan> spans=n.getSourceSpans();
        if(spans.isEmpty())throw new IllegalArgumentException("Missing source span");
        int start=spans.get(0).getLineIndex(),end=spans.get(spans.size()-1).getLineIndex();
        StringBuilder out=new StringBuilder(lines[start]);
        for(int i=start+1;i<=end;i++)out.append('\n').append(lines[i]);
        return out.toString();
    }
    private static final class Budget {
        int nodes,blocks,cells,math;
        boolean measure(Node n,int depth){
            if(depth>24 || ++nodes>3500)return false;
            if(n instanceof TableCell)cells++;
            else if(n instanceof Block)blocks++;
            else if(n instanceof MathNode)math++;
            for(Node c=n.getFirstChild();c!=null;c=c.getNext())if(!measure(c,depth+1))return false;
            return true;
        }
        boolean take(Budget part){
            if(nodes+part.nodes>3500 || blocks+part.blocks>300 || cells+part.cells>240 || math+part.math>192)return false;
            nodes+=part.nodes;blocks+=part.blocks;cells+=part.cells;math+=part.math;return true;
        }
    }
    private static final char MARK='\ue480';
    private static String shield(String s,List<MathNode> math){
        if(s.indexOf(MARK)>=0)return s;
        StringBuilder out=new StringBuilder();int start=0;
        for(int i=0;i<s.length() && math.size()<96;){
            char c=s.charAt(i);
            if(c=='`'){
                int end=i+1;while(end<s.length()&&s.charAt(end)=='`')end++;
                int close=s.indexOf(s.substring(i,end),end);i=close<0?end:close+end-i;continue;
            }
            if(c==']' && s.startsWith("](",i)){
                int end=s.indexOf(')',i+2);if(end>=0){i=end+1;continue;}
            }
            String close;boolean display;
            if(s.startsWith("\\(",i)){close="\\)";display=false;}
            else if(s.startsWith("\\[",i)){close="\\]";display=true;}
            else if(c=='$'){display=s.startsWith("$$",i);close=display?"$$":"$";}
            else {i+=c=='\\'?2:1;continue;}
            int from=i+close.length(),j=from;
            if(!display && c=='$' && (j>=s.length() || Character.isWhitespace(s.charAt(j)))){i++;continue;}
            for(;j<s.length() && j-from<=2048;j++){
                if(s.startsWith(close,j))break;
                if(!display && s.charAt(j)=='\n')break;
                if(s.charAt(j)=='\\')j++;
            }
            if(j>from && j<s.length() && s.startsWith(close,j) && (display || c!='$' ||
                (!Character.isWhitespace(s.charAt(j-1)) && (j+1==s.length() || !Character.isDigit(s.charAt(j+1)))))){
                if(c=='$' && !display && Character.isDigit(s.charAt(from)) && s.substring(from,j).matches("[0-9.,]+(?:\\s|[，。；]).+")){i++;continue;}
                int end=j+close.length();
                out.append(s,start,i).append(MARK).append((char)(MARK+1+math.size()));
                math.add(new MathNode(s.substring(i,end),close.length(),display));i=end;start=end;
            }else i=from;
        }
        return out.append(s,start,s.length()).toString();
    }
    private static void expand(Node parent,List<MathNode> math,int depth){
        if(depth>24)throw new IllegalArgumentException();
        for(Node n=parent.getFirstChild(),next;n!=null;n=next){
            next=n.getNext();
            if(n instanceof Text){
                String s=((Text)n).getLiteral();int start=0;
                for(int i=s.indexOf(MARK);i>=0 && i+1<s.length();i=s.indexOf(MARK,i+2)){
                    int which=s.charAt(i+1)-MARK-1;if(which<0||which>=math.size())continue;
                    if(i>start)n.insertBefore(new Text(s.substring(start,i)));
                    MathNode part=math.get(which);
                    n.insertBefore(new MathNode(part.original,part.display || part.original.startsWith("\\")?2:1,part.display));start=i+2;
                }
                if(start>0){if(start<s.length())n.insertBefore(new Text(s.substring(start)));n.unlink();}
            }else expand(n,math,depth+1);
        }
    }
    // No macros, file operations, arbitrary sizes, custom environments or remote resources.
    private static final Set<String> COMMANDS=new HashSet<>(Arrays.asList((
        "frac dfrac tfrac binom sqrt sum prod coprod int iint iiint oint lim limsup liminf min max inf sup log ln lg exp " +
        "sin cos tan cot sec csc arcsin arccos arctan sinh cosh tanh det gcd dim ker arg deg mod bmod pmod Pr varnothing " +
        "alpha beta gamma delta epsilon varepsilon zeta eta theta vartheta iota kappa lambda mu nu xi pi varpi rho varrho sigma varsigma tau upsilon phi varphi chi psi omega " +
        "Gamma Delta Theta Lambda Xi Pi Sigma Upsilon Phi Psi Omega infty partial nabla forall exists nexists neg land lor cup cap bigcup bigcap emptyset " +
        "in notin ni subset supset subseteq supseteq setminus to mapsto gets rightarrow leftarrow leftrightarrow Rightarrow Leftarrow Leftrightarrow " +
        "longrightarrow Longrightarrow implies iff neq ne le ge lt gt geq leq approx equiv sim simeq propto ll gg perp parallel mid pm mp div times cdot circ ast oplus otimes " +
        "dots cdots ldots vdots ddots quad qquad left right big Big bigg Bigg bigl bigr Bigl Bigr langle rangle lvert rvert lVert rVert vert Vert lceil rceil lfloor rfloor " +
        "hat widehat tilde widetilde bar overline underline vec dot ddot overbrace underbrace overset underset boxed limits nolimits displaystyle textstyle " +
        "mathbb mathbf mathit mathrm mathcal mathsf boldsymbol operatorname text rm bf begin end hline top bot triangle angle ell Re Im prime").split(" ")));
    private static final Pattern ENV=Pattern.compile("\\{(matrix|[bBpVv]matrix|aligned|align|cases|gathered|smallmatrix|array)\\}");
    private static final Pattern COLUMNS=Pattern.compile("\\{[clr]{1,8}\\}");
    // A small, non-evaluating grammar for display equations made only of text labels.
    static final class LabelEquation {
        final String top,bottom;final boolean boxed;
        LabelEquation(String t,String b,boolean box){top=t;bottom=b;boxed=box;}
    }
    private static final Pattern LABEL=Pattern.compile("\\\\text\\s*\\{([\\p{L}\\p{N} （）()，、。:：·+−/-]{1,60})\\}");
    private static final Pattern OP=Pattern.compile("[-+=]|\\\\(?:pm|mp|times|div|cdot)");
    private static final class Labels {
        final String tex;int pos;
        Labels(String s){tex=s;}
        void space(){while(pos<tex.length() && Character.isWhitespace(tex.charAt(pos)))pos++;}
        boolean eat(String token){space();if(!tex.startsWith(token,pos))return false;pos+=token.length();return true;}
        String line(){
            StringBuilder out=new StringBuilder();
            while(out.length()<120){
                space();Matcher label=LABEL.matcher(tex).region(pos,tex.length());
                if(!label.lookingAt()||label.group(1).trim().isEmpty())return null;
                out.append(label.group(1));pos=label.end();space();
                Matcher op=OP.matcher(tex).region(pos,tex.length());if(!op.lookingAt())return out.toString();
                String symbol=op.group();pos=op.end();
                switch(symbol){
                    case "-":symbol="−";break;
                    case "\\pm":symbol="±";break;
                    case "\\mp":symbol="∓";break;
                    case "\\times":symbol="×";break;
                    case "\\div":symbol="÷";break;
                    case "\\cdot":symbol="⋅";break;
                }
                out.append(' ').append(symbol).append(' ');
            }
            return null;
        }
    }
    static LabelEquation labels(String tex){
        if(tex.length()>768 || !tex.contains("\\text"))return null;
        Labels p=new Labels(tex);p.eat("\\displaystyle");boolean box=p.eat("\\boxed");
        if(box&&!p.eat("{"))return null;
        boolean fraction=p.eat("\\frac")||p.eat("\\dfrac");
        if(fraction&&!p.eat("{"))return null;
        String top=p.line(),bottom=null;if(top==null)return null;
        if(fraction){
            if(!p.eat("}")||!p.eat("{"))return null;
            bottom=p.line();if(bottom==null||!p.eat("}"))return null;
        }
        if(box&&!p.eat("}"))return null;
        p.space();return p.pos==tex.length()?new LabelEquation(top,bottom,box):null;
    }
    // Only recognize complete, unambiguous label diagrams. Never evaluate TeX in a label.
    static final class Diagram {
        final String[] left,right;final int output;final char align;
        Diagram(String[] l,String[] r,int out,char align){left=l;right=r;output=out;this.align=align;}
    }
    private static final Pattern GROUP=Pattern.compile("\\\\left\\s*\\.\\s*\\\\begin\\{array\\}\\s*\\{([clr])\\}(.+?)\\\\end\\{array\\}\\s*\\\\right\\s*\\\\\\}\\s*\\\\(?:longrightarrow|rightarrow|to)(?![a-zA-Z])(.+)",Pattern.DOTALL);
    private static final Pattern ARROW=Pattern.compile("\\\\(?:longrightarrow|rightarrow|to)(?![a-zA-Z])");
    static Diagram group(String tex){
        if(tex.length()>2048 || !tex.startsWith("\\left"))return null;
        Matcher m=GROUP.matcher(tex);if(!m.matches())return null;
        String[] left=m.group(2).trim().split(Pattern.quote("\\\\")),right=ARROW.split(m.group(3),-1);
        if(left.length<2||left.length>10||right.length>6)return null;
        for(String[] items:new String[][]{left,right})for(int i=0;i<items.length;i++){
            String label=items[i].trim();
            if(label.startsWith("\\text{")&&label.endsWith("}"))label=label.substring(6,label.length()-1).trim();
            if(!label.matches("[\\p{L}\\p{N} （）()，、。:：·+−/-]{1,60}"))return null;
            items[i]=label;
        }
        return new Diagram(left,right,-1,m.group(1).charAt(0));
    }
    private static final Pattern INPUT=Pattern.compile("([^─┐┘┤├│→\\r\\n]{1,80})─+([┐┘┤])");
    private static final Pattern OUTPUT=Pattern.compile("├─+→\\s*([^─┐┘┤├│→\\r\\n]{1,80})");
    static Diagram branches(String text,String lang){
        if(text.length()>4096||!text.contains("├")||!lang.matches("(?i)(text|plaintext|txt)?"))return null;
        String[] lines=text.trim().split("\\r?\\n");if(lines.length<3||lines.length>31)return null;
        String[] left=new String[lines.length];String right=null;int out=-1;
        for(int i=0;i<lines.length;i++){
            String line=lines[i].trim();Matcher input=INPUT.matcher(line),output=OUTPUT.matcher(line);
            if(input.matches()){
                if(input.group(2).charAt(0)!=(i==0?'┐':i==lines.length-1?'┘':'┤'))return null;
                left[i]=input.group(1).trim();if(left[i].isEmpty())return null;
            }else if(i==0||i==lines.length-1)return null;
            else if(output.matches()&&right==null){out=i;right=output.group(1).trim();}
            else if(!line.equals("│"))return null;
        }
        return right==null||right.isEmpty()?null:new Diagram(left,new String[]{right},out,'l');
    }
    static boolean allowed(String s){
        if(s.length()>1536 || s.isEmpty() || s.indexOf('%')>=0 || s.indexOf('@')>=0 || s.indexOf("^^")>=0)return false;
        int depth=0,ops=0;Deque<String> stack=new ArrayDeque<>();
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(c=='{' && ++depth>20 || c=='}' && --depth<0)return false;
            if(c!='\\')continue;
            if(++ops>160 || ++i>=s.length())return false;
            if("\\,;:! |{}_%#$&".indexOf(s.charAt(i))>=0)continue;
            int j=i;while(j<s.length() && Character.isLetter(s.charAt(j)))j++;
            String key=s.substring(i,j);if(!COMMANDS.contains(key))return false;
            if(key.equals("begin") || key.equals("end")){
                Matcher m=ENV.matcher(s).region(j,s.length());if(!m.lookingAt())return false;
                if(key.equals("begin")){if(stack.size()>=3 || (m.group(1).equals("array")&&!COLUMNS.matcher(s).region(m.end(),s.length()).lookingAt()))return false;stack.push(m.group(1));}
                else if(stack.isEmpty() || !stack.pop().equals(m.group(1)))return false;
            }
            i=j-1;
        }
        return depth==0 && stack.isEmpty();
    }
    static boolean web(String url){
        try{URI u=new URI(url);return url.length()<=4096 && u.getHost()!=null && u.getRawUserInfo()==null &&
            ("https".equalsIgnoreCase(u.getScheme())||"http".equalsIgnoreCase(u.getScheme()));}
        catch(Exception e){return false;}
    }
    static boolean local(String s){return s.matches("[a-zA-Z]:[/\\\\].+");}
    static int[] fit(int width,int height,int w,int h){
        double k=Math.min((double)width/w,(double)height/h);
        return new int[]{Math.max(1,(int)(w*k)),Math.max(1,(int)(h*k))};
    }
    private static final Pattern TOKEN=Pattern.compile("[a-zA-Z_][a-zA-Z_0-9]*|[0-9]+(?:\\.[0-9]+)?");
    private static final Set<String> KEYWORDS=new HashSet<>(Arrays.asList(("if else elif then fi try except finally catch throw throws from import as def lambda with yield for in while do break continue return pass async await class interface enum struct public private protected static final new this super switch case default function var val let const void float double int long boolean bool string char true false null True False None and not or end print package export select where join order group by limit insert into values").split(" ")));
    // Token classes: keyword, quoted string, number, comment. Bounded linear scanning.
    static List<int[]> colors(String code,String language){
        List<int[]> result=new ArrayList<>();if(code.length()>24000)return result;
        boolean hash=language.matches("(?i)py|python|sh|shell|bash|ruby|r|yaml|powershell|ps1");
        boolean sql=language.equalsIgnoreCase("sql");Matcher token=TOKEN.matcher(code);
        for(int i=0;i<code.length() && result.size()<1200;){
            char c=code.charAt(i);int from=i,type;
            if((hash && c=='#')||(!hash && code.startsWith("//",i))||(sql && code.startsWith("--",i))){
                int end=code.indexOf('\n',i);i=end<0?code.length():end;type=3;
            }else if(c=='\'' || c=='"' || c=='`'){
                i++;while(i<code.length()){char q=code.charAt(i++);if(q=='\\' && i<code.length())i++;else if(q==c || q=='\n')break;}type=1;
            }else if(token.region(i,code.length()).lookingAt()){
                i=token.end();if(Character.isDigit(c))type=2;else if(KEYWORDS.contains(sql?token.group().toLowerCase(Locale.ROOT):token.group()))type=0;else continue;
            }else{i++;continue;}
            result.add(new int[]{from,i,type});
        }return result;
    }
}
