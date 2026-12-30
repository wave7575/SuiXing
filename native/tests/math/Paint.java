package android.graphics;
/** Only for testing the math engine's system-font layout path, not actual glyph metrics. */
public class Paint {
 private float size;
 public Paint(int flags){}
 public Typeface setTypeface(Typeface t){return t;}
 public void setTextSize(float size){this.size=size;}
 public void getTextBounds(String s,int start,int end,Rect r){
   r.left=0;r.top=-Math.round(.8f*size);r.right=Math.round(size*(end-start));r.bottom=Math.round(.2f*size);
 }
}
