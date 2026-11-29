package com.learnai.roadmap;

public class RoadmapNotFoundException extends RuntimeException {

    public RoadmapNotFoundException() {
        super("Roadmap not found.");
    }
}
