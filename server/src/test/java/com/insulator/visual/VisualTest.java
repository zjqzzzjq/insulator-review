package com.insulator.visual;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.insulator.visual.dto.DetectParams;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class VisualTest {
    @Test void originalCoordinatesAndPadding() {
        var random=new Random(52);
        for (int i=0;i<200;i++) {
            int w=random.nextInt(320,8000), h=random.nextInt(240,8000);
            var t=Letterbox.fit(w,h,1280);
            int x1=random.nextInt(w), y1=random.nextInt(h);
            int x2=random.nextInt(x1+1,w+1), y2=random.nextInt(y1+1,h+1);
            for (int x:List.of(x1,x2)) assertEquals(x,t.originalX(t.left()+x*t.scale()));
            for (int y:List.of(y1,y2)) assertEquals(y,t.originalY(t.top()+y*t.scale()));
        }
        var t=Letterbox.fit(640,480,1280);
        var boxes=OnnxYoloDetector.decode(new float[][]{{200,200},{360,360},{120,120},{80,80},{.9f,.7f}},
                t,new DetectParams(1,"test",1280,.25,.45));
        assertEquals(1,boxes.size());
        assertEquals(70,boxes.getFirst().x1());
        assertEquals(80,boxes.getFirst().y1());
    }
    @Test void nmsKeepsExactBoundary() {
        var larger=new Nms.Candidate(0,0,20,10,.9);
        var half=new Nms.Candidate(0,0,10,10,.8);
        var disjoint=new Nms.Candidate(20,0,30,10,.7);
        var input=List.of(half,disjoint,larger);
        assertEquals(List.of(larger,half,disjoint),Nms.keep(input,.5));
        assertEquals(List.of(larger,disjoint),Nms.keep(input,.49));
    }
    @Test void strictOfflineArray() {
        var engine=new OfflineJsonEngine(Path.of("."),new ObjectMapper());
        assertTrue(engine.parse("[]").isEmpty());
        for (String input:List.of("{}", "null", "[] []", "[{}]", "[{\"x1\":0}]")) {
            assertThrows(VisualException.class,()->engine.parse(input));
        }
        assertEquals(1,engine.parse("[{\"classCode\":\"STRING\",\"score\":0.8,\"x1\":0,\"y1\":1,\"x2\":8,\"y2\":9}]").size());
    }
    @Test void separatedProjectionPeaks() {
        double[] values=new double[80];
        for (int i=8;i<75;i+=10) values[i]=100;
        assertEquals(7,ShedCountEstimator.countPeaks(values,5));
    }
}

