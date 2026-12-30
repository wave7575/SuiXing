package org.suixing.pocket;
import org.scilab.forge.jlatexmath.*;
public class LayoutTest {
 public static void main(String[] args){
   for(String s:new String[]{
     "\\displaystyle u=\\frac{\\bar X-\\mu_0}{\\sigma/\\sqrt n}",
     "\\displaystyle t=\\frac{\\bar X-\\mu_0}{S^*/\\sqrt n}",
     "\\displaystyle t=\\frac{\\bar X_1-\\bar X_2}{\\sqrt{S_p^2(1/n_1+1/n_2)}}",
     "x>c,\\quad c>0\\text{ 条件},\\quad\\theta>1",
     "x_i^2", "\\begin{array}{cc}1&2\\\\3&4\\end{array}", "\\frac{1}{n}\\sum_{i=1}^{n}x_i", "\\hat{\\beta}=(X^TX)^{-1}X^Ty", "\\int_0^1 x^2\\,dx=\\frac13", "\\begin{pmatrix}1&2\\\\3&4\\end{pmatrix}","\\begin{aligned}a&=1\\\\b&=2\\end{aligned}","\\sqrt{\\frac{1}{n-1}\\sum_{i=1}^n(x_i-\\bar{x})^2}","\\mathbb{E}[X]=\\mu"}){
     assert Reading.allowed(s):s;
     TeXIcon icon=new TeXFormula(s).createTeXIcon(TeXConstants.STYLE_DISPLAY,40);
     int w=icon.getIconWidth(), h=icon.getIconHeight();assert w>5 && h>10 && w*h<=760000:s;
     System.out.print(w+"x"+h+" ");
   }
   System.out.println("PASS: TeX layout & packaged font paths (mock Android platform)");
 }
}
