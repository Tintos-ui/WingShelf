package de.eaglemobile.viewer;

import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;


/** Per-review transport. No proxy, cookie jar, authenticator, redirect or URL supplied by Python. */
final class ResolverTransport implements AutoCloseable {
    private final Set<String> requested=new HashSet<>();
    private final long end=SystemClock.elapsedRealtime()+90000;
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService dns=Executors.newSingleThreadExecutor();
    private volatile Socket active;
    private volatile boolean closed;
    private int bytes;
    private boolean confirmed;

    ResolverTransport(){timer.schedule(this::close,90,TimeUnit.SECONDS);}
    static void check(boolean ok)throws IOException{if(!ok)throw new IOException("Unapproved resource or response");}
    int count(){return requested.size();}
    int bytes(){return bytes;}
    boolean stopped(){return closed||Thread.currentThread().isInterrupted()||SystemClock.elapsedRealtime()>=end;}
    void poll()throws InterruptedIOException{if(stopped())throw new InterruptedIOException("Review cancelled or expired");}
    static final String MDN="interactive-examples.mdn.mozilla.net";
    static boolean permittedAddress(String host,InetAddress ip){

        if(!MDN.equals(host)||!CaptureSource.external(ip))return false;
        byte[] b=ip.getAddress();
        if(b.length==4){
            int x=b[0]&255,y=b[1]&255,z=b[2]&255;
            return !(x==192&&(y==0||y==88&&z==99||y==31&&z==196||y==52&&z==193||y==175&&z==48));
        }
        // Exclude IETF special use and documentation, even on IPv6-only DNS.
        return b.length==16&&!(b[0]==32&&b[1]==1&&(b[2]&254)==0)
            &&!(b[0]==63&&(b[1]&240)==240);
    }
    private InetAddress address(String host)throws IOException{
        Future<InetAddress[]> lookup=dns.submit(()->InetAddress.getAllByName(host));
        long deadline=SystemClock.elapsedRealtime()+8000;
        try{
            while(SystemClock.elapsedRealtime()<deadline){
                poll();
                try{
                    InetAddress[] ips=lookup.get(150,TimeUnit.MILLISECONDS);
                    check(ips.length>0&&ips.length<=16);
                    InetAddress selected=ips[0];
                    for(InetAddress ip:ips){
                        check(permittedAddress(host,ip));
                        if(ip instanceof Inet4Address)selected=ip;
                    }
                    return selected;
                }catch(TimeoutException waiting){ /* bounded cooperative wait */ }
            }
            throw new SocketTimeoutException("DNS timeout");
        }catch(ExecutionException e){throw new IOException("Public DNS failed",e);}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException();}
        finally{lookup.cancel(true);}
    }
    private String mdnSelection;
    private boolean reviewed;
    static boolean media(String url){
        return url!=null&&url.matches("https://interactive-examples[.]mdn[.]mozilla[.]net/media/cc0-videos/[A-Za-z0-9_-]{1,100}[.]mp4");
    }
    static boolean page(String url){
        return url!=null&&url.matches("https://interactive-examples[.]mdn[.]mozilla[.]net/pages/tabbed/[A-Za-z0-9_-]{1,80}[.]html");
    }
    String select(android.content.Context context,String url,boolean explicit,ResolverWorker.Token token)throws Exception{
        poll();
        check(explicit&&!reviewed&&count()==0&&(media(url)||page(url)));
        reviewed=true;
        if(media(url))mdnSelection=url;
        else{
            check(requested.add(url));
            byte[] body=exchange(MDN,url,65536,"text/html");
            bytes+=body.length;
            String candidate=ResolverWorker.publicPage(context,url,body,token);
            check(media(candidate));
            mdnSelection=candidate;
        }
        poll();
        return mdnSelection;
    }
    byte[] preview(String accepted)throws IOException{
        poll();
        check(reviewed&&!confirmed&&media(accepted)&&accepted.equals(mdnSelection));
        confirmed=true;
        check(count()<2&&requested.add(accepted));
        byte[] data=exchange(MDN,accepted,8*1024*1024,"video/mp4");
        bytes+=data.length;
        return data;
    }
    private byte[] exchange(String host,String uri,int length,String mime)throws IOException{
        URI checked=CaptureSource.checked(uri);
        check(checked.toASCIIString().equals(uri)&&host.equals(checked.getHost())&&checked.getPort()==-1
                &&checked.getRawUserInfo()==null&&checked.getRawQuery()==null&&checked.getRawFragment()==null);
        InetAddress ip=address(host);
        try(Socket plain=new Socket(Proxy.NO_PROXY)){
            active=plain;
            poll();
            ScheduledFuture<?> alarm=timer.schedule(()->{try{plain.close();}catch(IOException ignored){}},12,TimeUnit.SECONDS);
            try{
                plain.connect(new InetSocketAddress(ip,443),6000);
                check(ip.equals(plain.getInetAddress()));
                plain.setSoTimeout(7000);
                SSLSocketFactory factory=(SSLSocketFactory)SSLSocketFactory.getDefault();
                try(SSLSocket tls=(SSLSocket)factory.createSocket(plain,host,443,true)){
                    SSLParameters p=tls.getSSLParameters();
                    p.setEndpointIdentificationAlgorithm("HTTPS");
                    p.setServerNames(Collections.singletonList(new SNIHostName(host)));
                    tls.setSSLParameters(p);
                    tls.setEnabledProtocols(new String[]{"TLSv1.2"});
                    tls.setSoTimeout(7000);
                    tls.startHandshake();
                    poll();
                    String req="GET "+URI.create(uri).getRawPath()+" HTTP/1.1\r\nHost: "+host+
                        "\r\nAccept-Encoding: identity\r\nUser-Agent: WingShelf-Android/1\r\nConnection: close\r\n\r\n";
                    tls.getOutputStream().write(req.getBytes(StandardCharsets.US_ASCII));
                    tls.getOutputStream().flush();
                    return read(new BufferedInputStream(tls.getInputStream()),length,mime);
                }
            }finally{alarm.cancel(false);}
        }finally{active=null;}
    }
    private byte[] read(InputStream in,int length,String mime)throws IOException{
        StringBuilder header=new StringBuilder();
        while(true){
            int b=in.read();
            check(b>=0&&b<=127&&header.length()<16384);
            header.append((char)b);
            int n=header.length();
            if(n>=4&&b==10&&header.substring(n-4).equals("\r\n\r\n"))break;
        }
        String[] lines=header.toString().split("\r\n");
        check(lines[0].startsWith("HTTP/1.1 200 "));
        boolean exact=false,typed=false;
        for(int i=1;i<lines.length;i++){
            int sep=lines[i].indexOf(':');
            check(sep>0);
            String key=lines[i].substring(0,sep).toLowerCase(Locale.ROOT);
            check(key.matches("[a-z0-9-]+"));
            String val=lines[i].substring(sep+1).trim();
            check(!key.equals("location")&&!key.equals("transfer-encoding")&&!key.equals("content-range")
                &&!key.equals("set-cookie")&&(!key.equals("content-encoding")||val.equalsIgnoreCase("identity")));
            if(key.equals("content-type")){
                check(!typed&&(mime.equalsIgnoreCase(val.split(";",2)[0].trim())));
                typed=true;
            }
            if(key.equals("content-length")){
                check(!exact&&val.matches("[1-9][0-9]{0,7}"));
                int actual=Integer.parseInt(val);
                check(actual<=length);
                length=actual;
                exact=true;
            }
        }
        check(exact&&(typed));
        byte[] body=new byte[length];
        new DataInputStream(in).readFully(body);
        poll();
        return body;
    }
    public void close(){
        closed=true;
        Socket s=active;
        if(s!=null)try{s.close();}catch(IOException ignored){}
        dns.shutdownNow();
        timer.shutdownNow();
    }
}
