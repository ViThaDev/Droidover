package com.macapk.gms;
import org.json.JSONObject;
public final class GoogleProfileValidationCheck {
 public static void main(String[] args)throws Exception{
  JSONObject response=new JSONObject().put("sub","fixture-id").put("name","Fixture Name").put("picture","https://lh3.googleusercontent.com/a/fixture").put("access_token","invented-excluded");
  JSONObject valid=GoogleProfileClient.validate(response,"fixture-id");
  if(valid.has("sub")||valid.has("access_token")||!valid.getString("name").equals("Fixture Name"))throw new AssertionError("profile allowlist");
  try{GoogleProfileClient.validate(response,"different-id");throw new AssertionError("identity mismatch accepted");}catch(SecurityException expected){}
  try{GoogleProfileClient.validate(new JSONObject().put("sub",123),"123");throw new AssertionError("non-string identity accepted");}catch(SecurityException expected){}
  for(String url:new String[]{"http://lh3.googleusercontent.com/a","https://lh3.googleusercontent.com.evil.invalid/a","https://googleusercontent.com@evil.invalid/a","https://lh3.googleusercontent.com:444/a","https://lh3.googleusercontent.com/a#fragment","https://127.0.0.1/a","file:///tmp/photo"}){
   try{GoogleProfileClient.photoUri(url);throw new AssertionError("invalid photo destination accepted");}catch(SecurityException expected){}
  }
  if(GoogleProfileClient.validate(new JSONObject().put("sub","fixture-id"),"fixture-id").has("picture"))throw new AssertionError("photo fabricated");
  var source=new java.awt.image.BufferedImage(1024,1024,java.awt.image.BufferedImage.TYPE_INT_RGB);var random=new java.util.Random(1);
  for(int y=0;y<1024;y++)for(int x=0;x<1024;x++)source.setRGB(x,y,random.nextInt());
  var bytes=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(source,"png",bytes);
  if(bytes.size()<=GoogleProfileClient.MAX_PHOTO)throw new AssertionError("large source fixture missing");
  byte[] avatar=GoogleProfileClient.thumbnail(bytes.toByteArray());var decoded=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(avatar));
  if(avatar.length>GoogleProfileClient.MAX_PHOTO || decoded.getWidth()!=192 || decoded.getHeight()!=192)throw new AssertionError("large photo thumbnail failed");
  try{GoogleProfileClient.thumbnail(new byte[0]);throw new AssertionError("empty image accepted");}catch(java.io.IOException expected){}
  try{GoogleProfileClient.thumbnail(new byte[]{1,2,3});throw new AssertionError("invalid image accepted");}catch(java.io.IOException expected){}
  System.out.println("PASS: actual account identity required, optional photo stays absent, restricted HTTPS destination, metadata allowlist");
 }
}
