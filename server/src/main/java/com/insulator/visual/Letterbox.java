package com.insulator.visual;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.FloatBuffer;

public record Letterbox(int width, int height, int size, double scale,
                        int resizedWidth, int resizedHeight, int left, int top) {
    public static Letterbox fit(int width, int height, int size) {
        if (width <= 0 || height <= 0 || size <= 0) throw new IllegalArgumentException("图像尺寸无效");
        double scale = Math.min((double) size / width, (double) size / height);
        int w = Math.max(1, (int) Math.round(width * scale));
        int h = Math.max(1, (int) Math.round(height * scale));
        return new Letterbox(width, height, size, scale, w, h, (size-w)/2, (size-h)/2);
    }

    public int originalX(double networkX) { return bounded((networkX-left)/scale, width); }
    public int originalY(double networkY) { return bounded((networkY-top)/scale, height); }

    private static int bounded(double value, int max) {
        return (int) Math.round(Math.max(0, Math.min(max, value)));
    }

    public FloatBuffer pixels(BufferedImage image) {
        BufferedImage canvas = new BufferedImage(size,size,BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        try {
            g.setColor(new Color(114,114,114));
            g.fillRect(0,0,size,size);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(image,left,top,resizedWidth,resizedHeight,null);
        } finally { g.dispose(); }
        int plane = size*size;
        float[] rgb = new float[3*plane];
        int[] row = new int[size];
        for (int y=0; y<size; y++) {
            canvas.getRGB(0,y,size,1,row,0,size);
            for (int x=0; x<size; x++) {
                int i=y*size+x, p=row[x];
                rgb[i]=((p>>>16)&255)/255f;
                rgb[plane+i]=((p>>>8)&255)/255f;
                rgb[2*plane+i]=(p&255)/255f;
            }
        }
        return FloatBuffer.wrap(rgb);
    }
}

