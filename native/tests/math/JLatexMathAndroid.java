package ru.noties.jlatexmath;
import java.io.*;
import android.graphics.Typeface;
public class JLatexMathAndroid {
 static final File base=new File("assets/org/scilab/forge/jlatexmath");
 public static InputStream getResourceAsStream(String name){
   try{return new FileInputStream(new File(base,name));}catch(Exception e){throw new IllegalArgumentException(name,e);}
 }
 public static Typeface loadTypeface(String path){if(!new File(base,path).isFile())throw new IllegalArgumentException(path);return new Typeface();}
}
