package com.insulator.visual;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class Nms {
    private Nms() {}

    public record Candidate(double left,double top,double right,double bottom,double score) {
        private double area() { return (right-left)*(bottom-top); }
        double overlap(Candidate other) {
            double w=Math.max(0, Math.min(right, other.right)-Math.max(left,other.left));
            double h=Math.max(0, Math.min(bottom, other.bottom)-Math.max(top,other.top));
            double intersection=w*h;
            return intersection/(area()+other.area()-intersection);
        }
    }

    public static List<Candidate> keep(List<Candidate> input,double threshold) {
        var sorted = new ArrayList<>(input);
        sorted.sort(Comparator.comparingDouble(Candidate::score).reversed());
        var selected = new ArrayList<Candidate>();
        for (var box : sorted) {
            if (selected.stream().noneMatch(prior -> box.overlap(prior)>threshold)) {
                selected.add(box);
                if (selected.size()==300) break; // Match the reference detector's max_det.
            }
        }
        return List.copyOf(selected);
    }
}

