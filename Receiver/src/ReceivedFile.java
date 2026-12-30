package local.menglong.transfer;

import android.content.*;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.*;
import java.util.Locale;

/** Preserve the real extension. Hand a user-selected download to storage; never execute received content. */
public final class ReceivedFile {
    private ReceivedFile(){}
    public static int limit(String name){return Inbox.limit(name);}
    public static boolean apk(String name){return name!=null&&name.toLowerCase(Locale.ROOT).endsWith(".apk");}
    public static String mime(String name){
        if(apk(name))return "application/vnd.android.package-archive";
        String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        String type=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        return type==null?"application/octet-stream":type;
    }
    public static void copy(Context ctx,File from,Uri to)throws IOException{
        if(to==null||!"content".equals(to.getScheme()))throw new IOException("保存位置无效");
        try(InputStream in=new FileInputStream(from);
            OutputStream out=ctx.getContentResolver().openOutputStream(to,"wt")){
            if(out==null)throw new IOException("无法写入");
            byte[] buffer=new byte[32768];int n;long count=0;
            while((n=in.read(buffer))>0){out.write(buffer,0,n);count+=n;}
            if(count!=from.length()||count==0)throw new IOException("文件不完整");
            out.flush();
        }
    }
    public static Uri downloads(Context ctx,File from,String name)throws IOException{
        if(Build.VERSION.SDK_INT<29||from.length()>limit(name)||!from.isFile())throw new IOException("不支持保存到下载目录");
        ContentResolver resolver=ctx.getContentResolver();
        ContentValues fields=new ContentValues();
        fields.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        fields.put(MediaStore.MediaColumns.MIME_TYPE,mime(name));
        fields.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Qinghuan");
        fields.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,fields);
        if(uri==null)throw new IOException("无法打开下载目录");
        boolean done=false;
        try{
            copy(ctx,from,uri);fields.clear();
            fields.put(MediaStore.MediaColumns.IS_PENDING,0);
            if(resolver.update(uri,fields,null,null)!=1)throw new IOException("无法保存到下载目录");
            done=true;return uri;
        }finally{if(!done)try{resolver.delete(uri,null,null);}catch(RuntimeException ignored){}}
    }
}
