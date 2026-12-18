package com.wodedianshi.tv;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.RSAKey;
import java.security.spec.*;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
/** CatVod-style Spider crypto helpers backed by Android/JCA primitives. */
public final class VodSpiderCrypto {
 private static final char[] HEX="0123456789abcdef".toCharArray();
 private VodSpiderCrypto(){}
 public static String md5(String s){return hash(s,"MD5");}
 public static String sha256(String s){return hash(s,"SHA-256");}
 private static String hash(String s,String a){if(s==null)return "";try{return hex(MessageDigest.getInstance(a).digest(s.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 public static String randomUrlSafe(int n){if(n<=0||n>1024)return "";byte[] b=new byte[n];new SecureRandom().nextBytes(b);return Base64.encodeToString(b,Base64.URL_SAFE|Base64.NO_PADDING|Base64.NO_WRAP);}
 public static String aes(String mode,boolean enc,String input,boolean in64,String key,String iv,boolean out64){
  try{
   if(mode!=null&&mode.contains("GCM")){byte[] data=!enc&&!in64?unhex(input):decode(input,in64);if(!enc&&data.length<16)return "";Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(enc?1:2,new SecretKeySpec(unhex(key),"AES"),new GCMParameterSpec(128,unhex(iv)));byte[] out=c.doFinal(data);return enc&&!out64?hex(out):encode(out,out64);}
   byte[] kb=pad(key.getBytes(StandardCharsets.UTF_8),16),ib=iv==null||iv.isEmpty()?null:pad(iv.getBytes(StandardCharsets.UTF_8),16);String tr=mode.startsWith("AES/CBC")?"AES/CBC/PKCS5Padding":mode.startsWith("AES/ECB")?"AES/ECB/PKCS5Padding":mode+"Padding";Cipher c=Cipher.getInstance(tr);SecretKeySpec ks=new SecretKeySpec(kb,"AES");if(ib==null)c.init(enc?1:2,ks);else c.init(enc?1:2,ks,new IvParameterSpec(ib));return encode(c.doFinal(decode(input,in64)),out64);
  }catch(Exception e){return "";}}
 public static String des(String mode,boolean enc,String input,boolean in64,String key,String iv,boolean out64){
  try{byte[] kb=pad(key.getBytes(StandardCharsets.UTF_8),16);if(kb.length==16){byte[] x=Arrays.copyOf(kb,24);System.arraycopy(kb,0,x,16,8);kb=x;}byte[] ib=iv==null||iv.isEmpty()?null:pad(iv.getBytes(StandardCharsets.UTF_8),8);String tr=mode.startsWith("DESede/CBC")?"DESede/CBC/PKCS5Padding":mode+"Padding";Cipher c=Cipher.getInstance(tr);SecretKeySpec ks=new SecretKeySpec(kb,"DESede");if(ib==null)c.init(enc?1:2,ks);else c.init(enc?1:2,ks,new IvParameterSpec(ib));return encode(c.doFinal(decode(input,in64)),out64);}catch(Exception e){return "";}}
 public static String rsa(String mode,boolean pub,boolean enc,String input,boolean in64,String pem,boolean out64){
  try{String begin=pub?"-----BEGIN PUBLIC KEY-----":"-----BEGIN PRIVATE KEY-----",end=pub?"-----END PUBLIC KEY-----":"-----END PRIVATE KEY-----";byte[] kb=Base64.decode(pem.replace("\r","").replace("\n","").replace(begin,"").replace(end,""),Base64.DEFAULT);KeyFactory f=KeyFactory.getInstance("RSA");Key key=pub?f.generatePublic(new X509EncodedKeySpec(kb)):f.generatePrivate(new PKCS8EncodedKeySpec(kb));String tr;int overhead;switch(mode){case "RSA/PKCS1":tr="RSA/ECB/PKCS1Padding";overhead=11;break;case "RSA/None/NoPadding":tr="RSA/ECB/NoPadding";overhead=0;break;case "RSA/None/OAEPPadding":tr="RSA/ECB/OAEPWithSHA-1AndMGF1Padding";overhead=42;break;default:return "";}Cipher c=Cipher.getInstance(tr);c.init(enc?1:2,key);if(!(key instanceof RSAKey))return "";int block=(((RSAKey)key).getModulus().bitLength()+7)/8,chunk=enc?block-overhead:block;byte[] data=decode(input,in64);ByteArrayOutputStream out=new ByteArrayOutputStream();for(int off=0;off<data.length;off+=chunk){int len=Math.min(chunk,data.length-off);byte[] v;if(overhead==0&&len<block){byte[] p=new byte[block];System.arraycopy(data,off,p,block-len,len);v=c.doFinal(p);}else v=c.doFinal(data,off,len);out.write(v);}return encode(out.toByteArray(),out64);}catch(Exception e){return "";}}
 private static byte[] decode(String s,boolean b){return b?Base64.decode(s.replace('_','/').replace('-','+'),Base64.DEFAULT):s.getBytes(StandardCharsets.UTF_8);}
 private static String encode(byte[] b,boolean base){return base?Base64.encodeToString(b,Base64.NO_WRAP):new String(b,StandardCharsets.UTF_8);}
 private static byte[] pad(byte[] b,int n){return b.length<n?Arrays.copyOf(b,n):b;}
 private static String hex(byte[] b){char[] o=new char[b.length*2];for(int i=0;i<b.length;i++){int v=b[i]&255;o[i*2]=HEX[v>>>4];o[i*2+1]=HEX[v&15];}return new String(o);}
 private static byte[] unhex(String s){if(s==null||(s.length()&1)!=0)throw new IllegalArgumentException("bad hex");byte[] o=new byte[s.length()/2];for(int i=0;i<o.length;i++){int h=Character.digit(s.charAt(i*2),16),l=Character.digit(s.charAt(i*2+1),16);if(h<0||l<0)throw new IllegalArgumentException("bad hex");o[i]=(byte)((h<<4)|l);}return o;}
}