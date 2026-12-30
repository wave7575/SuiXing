package android.graphics;
/** JVM stand-in only; no glyph drawing in layout tests. */
public class Typeface {
 public static Typeface create(String name,int style){return new Typeface();}
 public static Typeface create(Typeface t,int style){return new Typeface();}
 public boolean isItalic(){return false;}
 public boolean isBold(){return false;}
}
