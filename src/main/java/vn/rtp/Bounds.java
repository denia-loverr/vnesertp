package vn.rtp;

import java.util.concurrent.ThreadLocalRandom;

record Bounds(int low,int high) {
    static Bounds within(int min,int max,double center,double size) {
        // Reserve one block around the landing column inside the world border.
        int low=Math.max(min,(int)Math.ceil(center-size/2+1));
        int high=Math.min(max,(int)Math.floor(center+size/2-2));
        return new Bounds(Math.max(-29999982,low),Math.min(29999981,high));
    }
    boolean valid(){ return low<=high; }
    int pick(){ return ThreadLocalRandom.current().nextInt(low,high+1); }
    Bounds interior(int chunk){
        return interior(chunk,1);
    }
    Bounds interior(int chunk,int margin){
        return new Bounds(Math.max(low,chunk*16+margin),Math.min(high,chunk*16+15-margin));
    }
    static long secondsLeft(long nanos){return Math.max(0,Math.ceilDiv(nanos,1_000_000_000L));}
}
