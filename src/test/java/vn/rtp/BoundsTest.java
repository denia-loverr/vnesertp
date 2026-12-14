package vn.rtp;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BoundsTest {
    @Test void borderAndChunkEdges(){
        var bounds=Bounds.within(-50000,50000,0,60_000_000);
        assertEquals(new Bounds(-50000,50000),bounds);
        assertEquals(new Bounds(-15,-2),bounds.interior(-1));
        assertEquals(new Bounds(1,14),bounds.interior(0));
        assertEquals(new Bounds(-5,12),Bounds.within(-50000,50000,4,20));
        assertFalse(Bounds.within(30,40,0,20).valid());
    }
    @Test void cooldownDoesNotEndEarly(){
        assertEquals(30,Bounds.secondsLeft(29_999_999_999L));
        assertEquals(1,Bounds.secondsLeft(1));
        assertEquals(0,Bounds.secondsLeft(0));
        assertEquals(0,Bounds.secondsLeft(-1_000_000_000L));
    }
    @Test void endLandingStaysInsideLoadedChunk(){
        var bounds=new Bounds(-50000,50000);
        for(int chunk=-3125;chunk<=3125;chunk++){
            var inside=bounds.interior(chunk,2);
            if(!inside.valid()) continue;
            assertEquals(chunk,(inside.low()-2)>>4);
            assertEquals(chunk,(inside.high()+2)>>4);
        }
    }
}
