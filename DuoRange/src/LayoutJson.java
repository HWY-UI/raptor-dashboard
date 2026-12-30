package local.menglong.duorange;

import org.json.*;

/** Small UTF-8 design files only. Limit nesting before passing data to a recursive JSON parser. */
final class LayoutJson {
    private LayoutJson(){}
    static JSONObject object(String input)throws JSONException{
        if(input==null||input.isEmpty()||input.length()>65536)throw new JSONException("布局文件大小无效");
        String text=input.startsWith("\ufeff")?input.substring(1):input;
        int depth=0;boolean quote=false,escape=false;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(c==0)throw new JSONException("数据不完整");
            if(quote){
                if(escape)escape=false;
                else if(c=='\\')escape=true;
                else if(c=='"')quote=false;
                else if(c<' ')throw new JSONException("字符串含无效字符");
            }else if(c=='"')quote=true;
            else if(c=='{'||c=='['){if(++depth>5)throw new JSONException("布局嵌套过深");}
            else if(c=='}'||c==']'){if(--depth<0)throw new JSONException("括号不匹配");}
            else if(c=='\''||c=='/'||c=='#'||c=='='||c==';')throw new JSONException("仅支持标准布局 JSON");
        }
        if(quote||depth!=0)throw new JSONException("布局截断");
        JSONTokener reader=new JSONTokener(text);
        Object value=reader.nextValue();
        if(!(value instanceof JSONObject)||reader.nextClean()!=0)throw new JSONException("布局数据不完整");
        return (JSONObject)value;
    }
}
