package local.menglong.transfer;

import java.nio.charset.StandardCharsets;

/** QR Model 2, version 2-L, byte mode. Input is a locally generated IPv4 URL, never a code or file. */
final class AddressCode {
    static final int N=25;
    private final boolean[][] fixed=new boolean[N][N],grid=new boolean[N][N];
    private AddressCode(){}
    static boolean[][] encode(String url){
        if(url==null||url.length()>32||!url.matches("http://(?:[0-9]{1,3}\\.){3}[0-9]{1,3}:[0-9]{1,5}/"))
            throw new IllegalArgumentException("expected local address only");
        AddressCode code=new AddressCode();code.patterns();code.data(payload(url));return code.grid;
    }
    private void set(int x,int y,boolean dark){
        if(x>=0&&y>=0&&x<N&&y<N){grid[y][x]=dark;fixed[y][x]=true;}
    }
    private void finder(int x,int y){
        for(int dy=-4;dy<=4;dy++)for(int dx=-4;dx<=4;dx++){
            int d=Math.max(Math.abs(dy),Math.abs(dx));
            set(x+dx,y+dy,d!=2&&d!=4);
        }
    }
    private void patterns(){
        for(int i=0;i<N;i++){set(i,6,i%2==0);set(6,i,i%2==0);}
        finder(3,3);finder(N-4,3);finder(3,N-4);
        for(int y=-2;y<=2;y++)for(int x=-2;x<=2;x++)
            set(18+x,18+y,Math.max(Math.abs(x),Math.abs(y))!=1);
        int format=0x77c4; // L, checkerboard mask
        for(int i=0;i<15;i++){
            boolean bit=(format&(1<<i))!=0;
            if(i<=5)set(8,i,bit);
            else if(i==6)set(8,7,bit);
            else if(i==7)set(8,8,bit);
            else if(i==8)set(7,8,bit);
            else set(14-i,8,bit);
            if(i<8)set(N-1-i,8,bit);else set(8,N-15+i,bit);
        }
        set(8,N-8,true);
    }
    private static int multiply(int x,int y){
        int result=0;
        for(int i=7;i>=0;i--){
            result=(result<<1)^((result&128)==0?0:0x11d);
            if((y&(1<<i))!=0)result^=x;
        }
        return result;
    }
    private static int[] payload(String url){
        byte[] raw=url.getBytes(StandardCharsets.US_ASCII);
        int[] bytes=new int[44];
        bytes[0]=64|(raw.length>>4);bytes[1]=(raw.length&15)<<4;
        for(int i=0;i<raw.length;i++){bytes[i+1]|=(raw[i]&255)>>4;bytes[i+2]=(raw[i]&15)<<4;}
        for(int i=raw.length+2;i<34;i++)bytes[i]=(i-raw.length)%2==0?236:17;
        int[] divisor=new int[11],remainder=bytes.clone();divisor[0]=1;
        int root=1;
        for(int degree=0;degree<10;degree++){
            for(int i=degree+1;i>0;i--)divisor[i]^=multiply(divisor[i-1],root);
            root=multiply(root,2);
        }
        for(int i=0;i<34;i++){
            int leading=remainder[i];
            for(int j=0;j<11;j++)remainder[i+j]^=multiply(leading,divisor[j]);
        }
        System.arraycopy(remainder,34,bytes,34,10);
        return bytes;
    }
    private void data(int[] bytes){
        int bit=0;boolean up=true;
        for(int right=N-1;right>0;right-=2){
            if(right==6)right--;
            for(int i=0;i<N;i++)for(int x=right;x>=right-1;x--){
                int y=up?N-i-1:i;
                if(fixed[y][x])continue;
                boolean dark=bit<352&&(bytes[bit>>3]&(128>>(bit&7)))!=0;
                grid[y][x]=dark^((x+y)%2==0);bit++;
            }
            up=!up;
        }
    }
}
