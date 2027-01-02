package de.eaglemobile.viewer;

import java.net.InetAddress;

final class Policy {
    public static void main(String[] argv) throws Exception {
        String host = ResolverTransport.MDN;
        String page = "https://"+host+"/pages/tabbed/video.html";
        String mp4 = "https://"+host+"/media/cc0-videos/flower.mp4";
        assert ResolverTransport.page(page) && ResolverTransport.media(mp4);
        assert !ResolverTransport.media(page) && !ResolverTransport.page(mp4);
        for (String input : new String[]{page+"?a",page+"#a",mp4+"?a",page.replace(host,host+":443"),
            "blob:"+mp4,page.replace(host,"foo@"+host),mp4.replace(host,host+".invalid"),
            "https://www.instagram.com/","https://www.redgifs.com/",null}) {
            assert !ResolverTransport.page(input) && !ResolverTransport.media(input);
        }
        for (String ip : new String[]{"127.0.0.1","10.0.0.1","192.168.1.2","169.254.169.254",
            "100.64.0.2","::1","fc00::1","2001:db8::1","::ffff:127.0.0.1"}) {
            assert !ResolverTransport.permittedAddress(host,InetAddress.getByName(ip)) : ip;
        }
        System.out.println("PASS Java page, media and DNS policy");
    }
}
