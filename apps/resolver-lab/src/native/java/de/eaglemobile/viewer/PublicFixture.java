package de.eaglemobile.viewer;

import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import lab.resolver.Resolver;

/** Per-review transport. No proxy, cookie jar, authenticator, redirect or URL supplied by Python. */
final class PublicFixture implements AutoCloseable {
    static final String HOST="raw.githubusercontent.com";
    static final String PAGE="https://"+HOST+"/Tintos-ui/WingShelf/refs/heads/spike/android-resolver-lab-955/apps/resolver-lab/tests/fixture/watch.html";
    private final Map<String,String> hashes=new HashMap<>();
    private final Map<String,Integer> lengths=new HashMap<>();
    private final Set<String> requested=new HashSet<>();
    private final long end=SystemClock.elapsedRealtime()+90000;
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService dns=Executors.newSingleThreadExecutor();
    private volatile Socket active;
    private volatile boolean closed;
    private int bytes;
    private boolean confirmed;

    PublicFixture(){
        pin(PAGE,295,"fe8042fcf78a4143195f476d3012146e1df0450f3b24c0ec19c45b9ca08e4daf");
        pin(Resolver.BASE+"count.mpd",1871,"ab1d62eef7ecebd8651fa416caf5971022df5780cc9b9143d3d26b2b5bbbecca");
        pin(Resolver.BASE+"init-0.m4s",812,"60304ff7107a38c6a5d528f968a84db1cd99bbae49853a2fa6db3fade5434397");
        pin(Resolver.BASE+"init-1.m4s",764,"763a0862a7350c3f673bf6b44c516f2aa7ce4b1b8e959b327b32063c0014a8bd");
        pin(Resolver.BASE+"p-0-1.m4s",6398,"c54f779707ca43a063be5620dd3e6b9dbeb366dc83946315568a6bce0b30cc95");
        pin(Resolver.BASE+"p-0-2.m4s",5454,"940402e61970e073ec93e1d4da9984cb2061f7f47c06ea2b8bc7f03650812889");
        pin(Resolver.BASE+"p-1-1.m4s",25069,"54f114c4b849968fe6c9ed3a083aa863ba767311fdd6bcb8492679699a3b6ec7");
        pin(Resolver.BASE+"p-1-2.m4s",25727,"713670a83f54e15e254329fada4aeddd3c39ba3077e19fe303640b0877bde5cc");
        timer.schedule(this::close,90,TimeUnit.SECONDS);
    }
    private void pin(String uri,int size,String hash){lengths.put(uri,size);hashes.put(uri,hash);}
    static void check(boolean ok)throws IOException{if(!ok)throw new IOException("Unapproved resource or response");}
    int count(){return requested.size();}
    int bytes(){return bytes;}
    boolean stopped(){return closed||Thread.currentThread().isInterrupted()||SystemClock.elapsedRealtime()>=end;}
    void poll()throws InterruptedIOException{if(stopped())throw new InterruptedIOException("Review cancelled or expired");}
    void confirm()throws IOException{poll();check(count()==2&&!confirmed);confirmed=true;}
    static boolean allowed(InetAddress ip){
        if(!CaptureSource.external(ip))return false;
        byte[] a=ip.getAddress();
        if(a.length==4)return (a[0]&255)==185&&(a[1]&255)==199&&(a[2]&252)==108&&(a[3]&255)==133;
        return ip.getHostAddress().matches("2606:50c0:800[0-3]:(0:0:0:0:|:)154");
    }
    private InetAddress address()throws IOException{
        Future<InetAddress[]> lookup=dns.submit(()->InetAddress.getAllByName(HOST));
        long deadline=SystemClock.elapsedRealtime()+8000;
        try{
            while(SystemClock.elapsedRealtime()<deadline){
                poll();
                try{
                    InetAddress[] ips=lookup.get(150,TimeUnit.MILLISECONDS);
                    check(ips.length>0&&ips.length<=16);
                    InetAddress selected=ips[0];
                    for(InetAddress ip:ips){
                        check(allowed(ip));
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
    byte[] get(String uri)throws IOException{
        poll();
        check(lengths.containsKey(uri)&&CaptureSource.checked(uri).toASCIIString().equals(uri));
        check(count()==0?PAGE.equals(uri):count()==1?Resolver.DASH.equals(uri):confirmed);
        int length=lengths.get(uri);
        check(count()<8&&requested.add(uri)&&(bytes+=length)<=70000);
        InetAddress ip=address();
        try(Socket plain=new Socket(Proxy.NO_PROXY)){
            active=plain;
            poll();
            ScheduledFuture<?> alarm=timer.schedule(()->{try{plain.close();}catch(IOException ignored){}},12,TimeUnit.SECONDS);
            try{
                plain.connect(new InetSocketAddress(ip,443),6000);
                check(ip.equals(plain.getInetAddress()));
                plain.setSoTimeout(7000);
                SSLSocketFactory factory=(SSLSocketFactory)SSLSocketFactory.getDefault();
                try(SSLSocket tls=(SSLSocket)factory.createSocket(plain,HOST,443,true)){
                    SSLParameters p=tls.getSSLParameters();
                    p.setEndpointIdentificationAlgorithm("HTTPS");
                    p.setServerNames(Collections.singletonList(new SNIHostName(HOST)));
                    tls.setSSLParameters(p);
                    tls.setEnabledProtocols(new String[]{"TLSv1.2"});
                    tls.setSoTimeout(7000);
                    tls.startHandshake();
                    poll();
                    String req="GET "+URI.create(uri).getRawPath()+" HTTP/1.1\r\nHost: "+HOST+
                        "\r\nAccept-Encoding: identity\r\nUser-Agent: WingShelf-Android-Lab/1\r\nConnection: close\r\n\r\n";
                    tls.getOutputStream().write(req.getBytes(StandardCharsets.US_ASCII));
                    tls.getOutputStream().flush();
                    return read(new BufferedInputStream(tls.getInputStream()),length,hashes.get(uri));
                }
            }finally{alarm.cancel(false);}
        }finally{active=null;}
    }
    private byte[] read(InputStream in,int length,String hash)throws IOException{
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
        boolean exact=false;
        for(int i=1;i<lines.length;i++){
            int sep=lines[i].indexOf(':');
            check(sep>0);
            String key=lines[i].substring(0,sep).toLowerCase(Locale.ROOT);
            check(key.matches("[a-z0-9-]+"));
            String val=lines[i].substring(sep+1).trim();
            check(!key.equals("location")&&!key.equals("transfer-encoding")&&!key.equals("content-range")
                &&!key.equals("set-cookie")&&(!key.equals("content-encoding")||val.equalsIgnoreCase("identity")));
            if(key.equals("content-length")){check(!exact&&val.equals(""+length));exact=true;}
        }
        check(exact);
        byte[] body=new byte[length];
        new DataInputStream(in).readFully(body);
        poll();
        try{MessageDigest sha=MessageDigest.getInstance("SHA-256");sha.update(body);check(hash.equals(ImportQueue.digest(sha)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}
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
