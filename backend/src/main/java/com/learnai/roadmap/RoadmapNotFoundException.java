package com.learnai.roadmap;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

public class RoadmapNotFoundException extends CodedException {

    public RoadmapNotFoundException() {
        super(ErrorCode.ROADMAP_NOT_FOUND);
    }
}
