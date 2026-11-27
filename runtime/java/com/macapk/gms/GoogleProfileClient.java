package com.macapk.gms;

import java.io.*;
import java.net.*;
import java.util.*;
import org.json.JSONObject;

/** Trusted-worker-only Google profile retrieval; credentials never leave that worker. */
final class GoogleProfileClient {
 static final String SCOPE="oauth2:openid https://www.googleapis.com/auth/userinfo.profile";
 static final int MAX_PHOTO=262144;
 private GoogleProfileClient(){}
 static JSONObject fetch(String account,String packageName,String signature)throws Exception{
  if(!GmsStore.isProtectedWorker() || !GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(packageName))
   throw new SecurityException("Unsupported profile caller");
  String id=GmsStore.accountData(account,"accountId");
  if(id==null || id.isBlank())throw new SecurityException("Saved Google identity is unavailable");
  if(GmsStore.androidId()==0)CheckinClient.ensureAndroidId();
  Map<String,String> token=GoogleAuthClient.fetchAppToken(account,SCOPE,packageName,signature,false,true,true,null,null,15000,20000);
  if(token==null || token.get("Auth")==null || token.get("Auth").isBlank())
   throw new SecurityException("Google profile authorization failed");
  byte[] userinfo=get(new URI("https://openidconnect.googleapis.com/v1/userinfo"),token.get("Auth"),65536);
  JSONObject profile=validate(new JSONObject(new String(userinfo,java.nio.charset.StandardCharsets.UTF_8)),id);
  String picture=profile.optString("picture","");
  if(!picture.isEmpty())profile.put("image",Base64.getEncoder().encodeToString(thumbnail(get(photoUri(picture),null,4*1024*1024))));
  profile.remove("picture"); // apps receive the verified image, not an arbitrary download destination
  return profile;
 }
 static JSONObject validate(JSONObject response,String expectedId)throws Exception{
  if(expectedId==null || !(response.opt("sub") instanceof String) || !expectedId.equals(response.optString("sub",null)))
   throw new SecurityException("Google profile identity did not match");
  JSONObject out=new JSONObject();
  for(String key:new String[]{"name","given_name","family_name","picture"}){
   Object value=response.opt(key);
   if(value==null || value==JSONObject.NULL)continue;
   if(!(value instanceof String) || ((String)value).length()>(key.equals("picture")?4096:512))
    throw new SecurityException("Invalid Google profile field");
   if(key.equals("picture") && !((String)value).isEmpty())photoUri((String)value);
   out.put(key,value);
  }
  return out;
 }
 static URI photoUri(String text)throws Exception{
  URI uri=new URI(text);String host=uri.getHost();
  if(!"https".equalsIgnoreCase(uri.getScheme()) || host==null || uri.getRawUserInfo()!=null
    || uri.getRawFragment()!=null || (uri.getPort()!=-1 && uri.getPort()!=443)
    || !(host.equalsIgnoreCase("googleusercontent.com") || host.toLowerCase(Locale.ROOT).endsWith(".googleusercontent.com")))
   throw new SecurityException("Unsupported Google photo destination");
  return uri;
 }
 /** Google can return the full uploaded photo. Decode bounded dimensions in
  * the trusted worker and send only a small avatar through the broker. */
 static byte[] thumbnail(byte[] source)throws Exception{
  if(source.length==0 || source.length>4*1024*1024)throw new IOException("Google photo source size invalid");
  try(javax.imageio.stream.ImageInputStream stream=javax.imageio.ImageIO.createImageInputStream(new ByteArrayInputStream(source))){
   java.util.Iterator<javax.imageio.ImageReader> readers=javax.imageio.ImageIO.getImageReaders(stream);
   if(!readers.hasNext())throw new IOException("Google photo format unsupported");
   javax.imageio.ImageReader reader=readers.next();
   try{
    reader.setInput(stream,true,true);int width=reader.getWidth(0),height=reader.getHeight(0);
    if(width<=0 || height<=0 || width>8192 || height>8192 || (long)width*height>16_777_216)
     throw new IOException("Google photo dimensions invalid");
    var params=reader.getDefaultReadParam();int sample=Math.max(1,Math.min(width,height)/512);
    params.setSourceSubsampling(sample,sample,0,0);
    java.awt.image.BufferedImage decoded=reader.read(0,params);
    double scale=Math.min(1.0,192.0/Math.max(width,height));
    var resized=new java.awt.image.BufferedImage(Math.max(1,(int)Math.round(width*scale)),Math.max(1,(int)Math.round(height*scale)),java.awt.image.BufferedImage.TYPE_INT_ARGB);
    java.awt.Graphics2D graphics=resized.createGraphics();
    try{graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);graphics.drawImage(decoded,0,0,resized.getWidth(),resized.getHeight(),null);}finally{graphics.dispose();}
    ByteArrayOutputStream output=new ByteArrayOutputStream();
    if(!javax.imageio.ImageIO.write(resized,"png",output) || output.size()>MAX_PHOTO)throw new IOException("Google photo thumbnail size invalid");
    return output.toByteArray();
   }finally{reader.dispose();}
  }
 }
 private static byte[] get(URI uri,String token,int limit)throws Exception{
  javax.net.ssl.HttpsURLConnection connection=(javax.net.ssl.HttpsURLConnection)uri.toURL().openConnection();
  connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(15000);connection.setReadTimeout(20000);
  connection.setUseCaches(false);connection.setRequestProperty("Accept",token==null?"image/*":"application/json");
  if(token!=null)connection.setRequestProperty("Authorization","Bearer "+token);
  try{
   int status=connection.getResponseCode();
   if(status!=200)throw new IOException("Google profile HTTP_"+status);
   try(InputStream input=connection.getInputStream()){
    byte[] bytes=input.readNBytes(limit+1);
    if(bytes.length==0)throw new IOException(token==null?"Google photo response empty":"Google userinfo response empty");
    if(bytes.length>limit)throw new IOException(token==null?"Google photo source size invalid":"Google userinfo response size invalid");
    return bytes;
   }
  }finally{connection.disconnect();}
 }
}
