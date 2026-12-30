package local.menglong.duorange;

import android.content.*;
import android.util.Base64;
import java.io.*;
import java.net.URI;
import java.security.cert.X509Certificate;
import java.util.*;
import org.json.*;
import local.menglong.transfer.ReceivedFile;

/** Local opt-in pairing and a bounded private inbox. No file paths come from the server. */
final class PushStore {
    final SharedPreferences pair,files;
    private final File root;
    private static final long MB=1048576;
    static final int MAX=8;
    PushStore(Context context){
        pair=context.getSharedPreferences("pc.pair",0);
        files=context.getSharedPreferences("pc.inbox",0);
        root=new File(context.getFilesDir(),"pc-inbox");
    }
    String id(){return pair.getString("device","");}
    String address(){return pair.getString("address","");}
    String token(){return pair.getString("token","");}
    boolean paired(){return !id().isEmpty()&&StationTransport.token(token());}
    StationTransport client()throws Exception{
        return new StationTransport(StationTransport.address(address()),
            StationTransport.certificate(Base64.decode(pair.getString("der",""),Base64.NO_WRAP)));
    }
    void remember(URI base,X509Certificate cert,String response)throws Exception{
        JSONObject data=new JSONObject(response);
        String device=data.getString("id"),secret=data.getString("token");
        if(!device.matches("[a-f0-9]{8}")||!StationTransport.token(secret)||data.length()!=2)throw new IOException("配对响应无效");
        if(!pair.edit().clear().putString("address",base.toASCIIString())
            .putString("der",Base64.encodeToString(cert.getEncoded(),Base64.NO_WRAP))
            .putString("device",device).putString("token",secret).commit()){
            forget();throw new IOException("无法保存配对");
        }
    }
    void forget(){pair.edit().clear().apply();}
    static final class Item {
        final String id,name,kind,hash,source;
        final long bytes,when;
        Item(String json)throws JSONException,IOException{
            JSONObject data=new JSONObject(json);
            id=data.getString("id");name=data.getString("name");hash=data.getString("sha256");kind=data.getString("kind");
            Object number=data.get("size");
            if(!(number instanceof Long||number instanceof Integer)||!(data.get("name") instanceof String))
                throw new IOException("文件信息格式错误");
            bytes=data.getLong("size");when=data.optLong("time",0);
            if(!StationTransport.job(id)||!hash.matches("[0-9a-f]{64}")||!kind.matches("file|apk|update")||
                ReceivedFile.apk(name)!=!kind.equals("file")||bytes<1||bytes>ReceivedFile.limit(name)||
                kind.equals("update")&&bytes>UpdateTransport.APK_MAX)throw new IOException("文件信息或大小不符合限制");
            source=json;
        }
        String description(){
            return (kind.equals("update")?"仪表更新":kind.equals("apk")?"APK 安装包":"文件")+"　·　"+
                (bytes>=MB?String.format(Locale.ROOT,"%.2f MiB",bytes/(double)MB):((bytes+1023)/1024)+" KiB")+"\n"+name;
        }
        boolean matches(Item other){
            return other!=null&&id.equals(other.id)&&name.equals(other.name)&&kind.equals(other.kind)&&
                hash.equals(other.hash)&&bytes==other.bytes;
        }
    }
    File file(Item item){return new File(root,item.id+(ReceivedFile.apk(item.name)?".apk":".data"));}
    Item item(String key){
        if(!StationTransport.job(key))return null;
        try{
            Item item=new Item(files.getString(key,""));
            if(key.equals(item.id)&&file(item).isFile()&&file(item).length()==item.bytes)return item;
        }catch(Exception ignored){}
        return null;
    }
    List<Item> items(){
        List<Item> result=new ArrayList<>();
        for(String key:files.getAll().keySet()){
            Item next=item(key);if(next!=null)result.add(next);
        }
        result.sort((a,b)->Long.compare(b.when,a.when));return result;
    }
    boolean room(Item item){
        List<Item> list=items();
        long total=item.bytes;
        for(Item other:list)total+=other.bytes;
        return list.size()<MAX&&total<=512*MB;
    }
    File prepare(Item next)throws IOException{
        if(!room(next)||(!root.isDirectory()&&!root.mkdirs())||root.getUsableSpace()<next.bytes+32*MB)
            throw new IOException("暂存空间不足");
        return File.createTempFile("in-",".part",root);
    }
    void prune(){
        File[] contents=root.listFiles();
        if(contents!=null)for(File file:contents){
            String name=file.getName();
            if(name.startsWith("in-")&&name.endsWith(".part")||
                name.matches("[a-f0-9]{32}\\.(apk|data)")&&!files.contains(name.substring(0,32)))file.delete();
        }
        for(String key:files.getAll().keySet())if(item(key)==null)files.edit().remove(key).apply();
    }
    void save(Item next,File verified)throws IOException,JSONException{
        String data=new JSONObject(next.source).put("time",System.currentTimeMillis()).toString();
        File dest=file(next);
        if(verified.length()!=next.bytes||dest.exists()||!verified.renameTo(dest))throw new IOException("暂存失败");
        if(!files.edit().putString(next.id,data).commit()){
            files.edit().remove(next.id).apply();dest.delete();throw new IOException("无法写入文件信息");
        }
    }
    boolean delete(Item item){
        File existing=file(item);
        if(existing.exists()&&!existing.delete())return false;
        files.edit().remove(item.id).apply();return true;
    }
}
