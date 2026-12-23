package com.android.inputmethod.latin.inputlogic;

import java.util.*;
import java.nio.ByteBuffer;

// Read only the matching branch of QRboard's bundled v202 LatinIME dictionaries.
final class Trie {
    private final ByteBuffer data;
    private final String table;
    private final int root;
    private int cursor;
    private int read(int n) {
        int value=0;
        while(n-->0) value=(value<<8)|(data.get(cursor++)&255);
        return value;
    }
    private String chars(boolean multi, String map) {
        StringBuilder b=new StringBuilder();
        do {
            int x=read(1);
            if(x==31) break;
            if(x<31) b.appendCodePoint((x<<16)|read(2));
            else if(map.isEmpty()) b.append((char)x);
            else b.append(map.charAt(x-32));
        } while(multi);
        return b.toString();
    }
    Trie(ByteBuffer bytes) {
        data=bytes;
        if(read(4)!=0x9bc13afe || read(2)!=202) throw new IllegalArgumentException();
        cursor=8;
        root=read(4);
        String map="";
        while(cursor<root) {
            String k=chars(true,""),v=chars(true,"");
            if(k.equals("codePointTable"))map=v;
        }
        table=map;
    }
    private final String[] words=new String[3];
    private final int[] scores=new int[3];
    private int budget;
    synchronized String[] find(String prefix) {
        Arrays.fill(words,null);
        Arrays.fill(scores,-1);
        budget=12000;
        visit(root,"",prefix);
        return words.clone();
    }
    private void visit(int position,String start,String prefix) {
        if(start.length()>48)return;
        cursor=position;
        int n=read(1);
        if(n>=128)n=((n&127)<<8)|read(1);
        while(n-->0 && --budget>=0) {
            int f=read(1);
            String w=start+chars((f&32)!=0,table);
            int score=(f&16)!=0?read(1):-1;
            int child=cursor+read(f>>6);
            if((f&8)!=0)cursor+=read(2);
            if((f&4)!=0) {
                int flags;
                do {flags=read(1);cursor+=(flags>>4)&3;} while((flags&128)!=0);
            }
            if(!w.startsWith(prefix) && !prefix.startsWith(w))continue;
            if(score>0 && (f&3)==0 && w.length()>prefix.length() && w.startsWith(prefix)){
                for(int i=0;i<3;i++)if(score>scores[i]){
                    for(int j=2;j>i;j--){scores[j]=scores[j-1];words[j]=words[j-1];}
                    scores[i]=score;words[i]=w;break;
                }
            }
            if((f>>6)!=0){
                int next=cursor; visit(child,w,prefix); cursor=next;
            }
        }
    }
}
