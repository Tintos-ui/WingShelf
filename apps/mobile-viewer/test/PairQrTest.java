package de.eaglemobile.viewer;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.nio.file.*;
import java.util.*;
public class PairQrTest {
    public static void main(String[] args)throws Exception{
        List<String> rows=Files.readAllLines(Paths.get(args[0]));int scale=5, n=(rows.size()+8)*scale;int[] pixels=new int[n*n];Arrays.fill(pixels,0xffffffff);
        for(int y=0;y<rows.size();y++)for(int x=0;x<rows.size();x++)if(rows.get(y).charAt(x)=='1')
            for(int j=0;j<scale;j++)for(int i=0;i<scale;i++)pixels[((y+4)*scale+j)*n+(x+4)*scale+i]=0xff000000;
        Result result=new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(n,n,pixels))));
        Connection.Pair p=Connection.Pair.parse(result.getText());
        if(!p.base.equals("http://192.168.150.21:41732")||!p.code.equals(String.join("",Collections.nCopies(64,"a"))))throw new AssertionError("Wrong pairing URL");
        for(String bad:new String[]{"https://example.com","eaglemobile://pair?host=8.8.8.8&port=41732&code="+p.code,"eaglemobile://pair?host=192.168.150.21&port=80&code="+p.code,"eaglemobile://pair?host=192.168.150.21&port=41732&code="+p.code+"&other=1"}){
            try{Connection.Pair.parse(bad);throw new AssertionError("accepted "+bad);}catch(Exception expected){}
        }
        System.out.println("Desktop QR → ZXing decode → Android pairing parser: PASS");
    }
}
