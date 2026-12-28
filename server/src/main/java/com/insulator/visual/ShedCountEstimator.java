package com.insulator.visual;

import com.insulator.visual.dto.RawBox;
import java.awt.image.BufferedImage;

/** Optional edge-projection estimate. Ambiguous or very small crops have no estimate. */
public final class ShedCountEstimator {
    private ShedCountEstimator() {}

    public static Integer estimate(BufferedImage image,RawBox box) {
        int w=box.x2()-box.x1(), h=box.y2()-box.y1();
        int stride=Math.max(1,(Math.max(w,h)+511)/512);
        int cols=(w-1)/stride+1, rows=(h-1)/stride+1;
        if (Math.min(cols,rows)<6 || Math.max(cols,rows)<24) return null;
        double[][] grey=new double[rows][cols];
        for (int y=0;y<rows;y++) for (int x=0;x<cols;x++) {
            int rgb=image.getRGB(box.x1()+x*stride,box.y1()+y*stride);
            grey[y][x]=.299*((rgb>>>16)&255)+.587*((rgb>>>8)&255)+.114*(rgb&255);
        }
        double weight=0,sx=0,sy=0,sxx=0,syy=0,sxy=0;
        double[][] edges=new double[rows][cols];
        for (int y=1;y<rows-1;y++) for (int x=1;x<cols-1;x++) {
            double gx=grey[y-1][x+1]+2*grey[y][x+1]+grey[y+1][x+1]
                    -grey[y-1][x-1]-2*grey[y][x-1]-grey[y+1][x-1];
            double gy=grey[y+1][x-1]+2*grey[y+1][x]+grey[y+1][x+1]
                    -grey[y-1][x-1]-2*grey[y-1][x]-grey[y-1][x+1];
            double e=Math.hypot(gx,gy);
            edges[y][x]=e;
            weight+=e; sx+=e*x; sy+=e*y; sxx+=e*x*x; syy+=e*y*y; sxy+=e*x*y;
        }
        if (weight==0) return null;
        double xx=sxx/weight-Math.pow(sx/weight,2), yy=syy/weight-Math.pow(sy/weight,2);
        double xy=sxy/weight-(sx/weight)*(sy/weight);
        if (Math.hypot(xx-yy,2*xy)<.2*(xx+yy)) return null;
        double angle=.5*Math.atan2(2*xy,xx-yy), ux=Math.cos(angle), uy=Math.sin(angle);
        int offset=(int)Math.ceil(Math.hypot(cols,rows));
        double[] projection=new double[2*offset+1];
        for (int y=1;y<rows-1;y++) for (int x=1;x<cols-1;x++) {
            projection[offset+(int)Math.round(x*ux+y*uy)]+=edges[y][x];
        }
        int peaks=countPeaks(projection,Math.max(2,(int)Math.ceil(5.0/stride)));
        return peaks<2 ? null : peaks;
    }

    static int countPeaks(double[] values,int distance) {
        double[] smooth=new double[values.length];
        double max=0;
        for (int i=1;i<values.length-1;i++) {
            smooth[i]=(values[i-1]+values[i]+values[i+1])/3;
            max=Math.max(max,smooth[i]);
        }
        int count=0, last=-distance;
        for (int i=1;i<smooth.length-1;i++) {
            if (smooth[i]<=0 || smooth[i]<.3*max || smooth[i]<=smooth[i-1] || smooth[i]<smooth[i+1]) continue;
            if (i-last>=distance) { count++; last=i; }
            else if (smooth[i]>smooth[last]) last=i;
        }
        return count;
    }
}

