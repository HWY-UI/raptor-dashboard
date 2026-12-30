package local.menglong.duorange;

import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.net.URI;
import java.util.*;

/** A manifest is an offer, never authority to install an APK. Always compare against the installed signer. */
final class UpdateRelease {
    final String name,notes,digest,raw;
    final long code,bytes;
    final URI apk;
    private UpdateRelease(String name,long code,String notes,String digest,long bytes,URI apk,String raw){
        this.name=name;this.code=code;this.notes=notes;this.digest=digest;this.bytes=bytes;this.apk=apk;this.raw=raw;
    }
    private static String string(JsonReader reader,int max,boolean multiline)throws IOException{
        if(reader.peek()!=JsonToken.STRING)throw new IOException("更新清单字段类型错误");
        String s=reader.nextString();
        if(s.length()>max||!multiline&&!s.equals(s.trim()))throw new IOException("更新清单字段长度或格式错误");
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(multiline&&(c=='\n'||c=='\r'||c=='\t'))continue;
            if(Character.isISOControl(c)||Character.getType(c)==Character.FORMAT)
                throw new IOException("更新清单含有不可见控制字符");
        }
        return s;
    }
    private static long number(JsonReader reader,long max)throws IOException{
        if(reader.peek()!=JsonToken.NUMBER)throw new IOException("版本号和文件大小必须是正整数");
        String token=reader.nextString();
        try{
            if(token.matches("[1-9][0-9]{0,18}")){
                long value=Long.parseLong(token);
                if(value<=max)return value;
            }
        }catch(NumberFormatException ignored){}
        throw new IOException("版本号或文件大小超出范围");
    }
    static UpdateRelease parse(String raw,URI address,String expectedPackage)throws IOException{
        if(raw==null||raw.isEmpty()||raw.length()>UpdateTransport.MANIFEST_MAX)throw new IOException("更新清单为空或过大");
        String name="",pkg="",file="",notes="",sha="";
        long size=0,code=0;
        Set<String> seen=new HashSet<>();
        try(JsonReader reader=new JsonReader(new StringReader(raw))){
            reader.setLenient(false);
            reader.beginObject();
            while(reader.hasNext()){
                String key=reader.nextName();
                if(!seen.add(key))throw new IOException("更新清单有重复字段");
                switch(key){
                    case "packageName":pkg=string(reader,192,false);break;
                    case "versionName":name=string(reader,64,false);break;
                    case "versionCode":code=number(reader,Integer.MAX_VALUE);break;
                    case "size":size=number(reader,UpdateTransport.APK_MAX);break;
                    case "file":file=string(reader,2048,false);break;
                    case "sha256":sha=string(reader,64,false);break;
                    case "notes":notes=string(reader,1400,true).trim();break;
                    default:throw new IOException("无法识别更新清单字段");
                }
            }
            reader.endObject();
            if(reader.peek()!=JsonToken.END_DOCUMENT)throw new IOException("更新清单包含多余数据");
        }catch(IllegalStateException|IllegalArgumentException invalid){
            throw new IOException("更新清单格式不正确");
        }
        if(!pkg.equals(expectedPackage))throw new IOException("更新清单与当前应用包名不匹配");
        if(!name.matches("[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}")||code==0||size==0||
            !sha.matches("[a-fA-F0-9]{64}")||file.isEmpty())throw new IOException("清单缺少有效版本、大小、下载地址或 SHA-256");
        if(address==null&&!"inbox.apk".equals(file))throw new IOException("本机更新文件标识无效");
        URI url=address==null?null:UpdateTransport.GITHUB.equals(address.toASCIIString())?
            UpdateTransport.githubApk(name,file):UpdateTransport.resolve(address,file);
        if(url!=null&&!url.getPath().toLowerCase(Locale.ROOT).endsWith(".apk"))throw new IOException("清单中的文件须为 APK");
        return new UpdateRelease(name,code,notes,sha.toLowerCase(Locale.ROOT),size,url,raw);
    }
    String sizeText(){
        return bytes>=1048576?String.format(Locale.ROOT,"%.2f MiB",bytes/1048576d):Math.max(1,(bytes+1023)/1024)+" KiB";
    }
    boolean newer(PackageInfo current){return current!=null&&code>current.getLongVersionCode();}
    static PackageInfo installed(Context app)throws PackageManager.NameNotFoundException{
        return app.getPackageManager().getPackageInfo(app.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
    }
    private static Signature[] signers(PackageInfo info){
        return info==null||info.signingInfo==null?null:info.signingInfo.getApkContentsSigners();
    }
    static void verify(PackageInfo own,PackageInfo other,UpdateRelease offer)throws IOException{
        if(own==null||other==null||own.packageName==null||!own.packageName.equals(other.packageName))
            throw new IOException("安装包损坏或包名不匹配");
        Signature[] known=signers(own),given=signers(other);
        if(known==null||known.length==0||given==null||!Arrays.equals(known,given))
            throw new IOException("安装包签名与本机版本不一致");
        if(other.getLongVersionCode()<=own.getLongVersionCode())throw new IOException("签名一致，所选版本未高于当前版本");
        if(offer!=null&&(other.getLongVersionCode()!=offer.code||!offer.name.equals(other.versionName)))
            throw new IOException("安装包版本与清单不一致");
        if(other.applicationInfo==null||other.applicationInfo.minSdkVersion>Build.VERSION.SDK_INT)
            throw new IOException("当前安卓版本不支持此安装包");
        if((other.applicationInfo.flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0)
            throw new IOException("不能安装调试版本");
    }
    static PackageInfo verifyFile(Context context,File file,UpdateRelease offer)throws IOException{
        try{
            PackageManager pm=context.getPackageManager();
            PackageInfo other=pm.getPackageArchiveInfo(file.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
            verify(installed(context),other,offer);
            return other;
        }catch(PackageManager.NameNotFoundException|RuntimeException invalid){
            throw new IOException("无法核验安装包，请核对文件");
        }
    }
}
