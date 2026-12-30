package local.menglong.transfer;

import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public final class CodeTest {
    public static void main(String[] args)throws Exception{
        int i=0;
        for(String uri:new String[]{"http://10.0.2.15:8765/","http://192.168.255.254:65535/","http://10.0.0.1:80/","http://172.31.255.254:49601/"}){
            boolean[][] data=AddressCode.encode(uri);
            int size=(AddressCode.N+8)*10;
            BufferedImage image=new BufferedImage(size,size,BufferedImage.TYPE_INT_RGB);
            for(int row=0;row<size;row++)for(int col=0;col<size;col++){
                int y=row/10-4,x=col/10-4;
                boolean black=x>=0&&x<AddressCode.N&&y>=0&&y<AddressCode.N&&data[y][x];
                image.setRGB(col,row,black?0:0xffffff);
            }
            if(!ImageIO.write(image,"png",new File(args[0],"address-"+i+".png")))throw new AssertionError();
            i++;
        }
        for(String uri:new String[]{"http://10.0.0.1:80/12345678","http://10.0.0.1:80/?pin=12345678","ftp://10.0.2.15:8765/","http://bad/"}){
            try{AddressCode.encode(uri);throw new AssertionError("payload accepted");}catch(IllegalArgumentException ok){}
        }
        System.out.println("CodeTest PASS four IPv4 URL fixtures; paths, credentials and PIN excluded");
    }
}
