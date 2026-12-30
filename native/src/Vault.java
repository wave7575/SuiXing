package org.suixing.pocket;
import android.content.SharedPreferences;
import android.security.keystore.*;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class Vault {
 private static final String NAME="pocket.pairing";
 private static SecretKey key()throws Exception{return getKey(NAME);}
 static SecretKey cacheKey()throws Exception{return getKey("pocket.cache.v2");}
 private static synchronized SecretKey getKey(String alias)throws Exception{
   KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
   if(store.containsAlias(alias))return (SecretKey)store.getKey(alias,null);
   KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
   gen.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());return gen.generateKey();
 }
 static void save(SharedPreferences p,String origin,String id,String secret)throws Exception{
   Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());c.updateAAD((origin+"\n"+id).getBytes("UTF-8"));
   String data=Base64.encodeToString(c.doFinal(secret.getBytes("UTF-8")),Base64.NO_WRAP);
   if(!p.edit().putString("origin",origin).putString("id",id).putString("iv",Base64.encodeToString(c.getIV(),Base64.NO_WRAP)).putString("pair",data).commit())throw new java.io.IOException();
 }
 static String read(SharedPreferences p,String origin,String id)throws Exception{
   Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(p.getString("iv",""),0)));c.updateAAD((origin+"\n"+id).getBytes("UTF-8"));
   return new String(c.doFinal(Base64.decode(p.getString("pair",""),0)),"UTF-8");
 }
}
