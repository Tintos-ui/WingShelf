package de.wingshelf.neutralcheck;

/** Exactly four rows of four groups as in the visible PC comparison window. */
final class PublicDigest {
    static String format(String digest){
        if(digest==null||!digest.matches("[a-f0-9]{64}"))throw new IllegalArgumentException();
        StringBuilder out=new StringBuilder(79);
        for(int i=0;i<16;i++){
            if(i!=0)out.append(i%4==0?'\n':' ');
            out.append(digest,4*i,4*i+4);
        }
        return out.toString();
    }
}
