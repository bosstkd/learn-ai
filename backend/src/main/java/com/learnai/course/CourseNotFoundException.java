package com.learnai.course;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

public class CourseNotFoundException extends CodedException {

    public CourseNotFoundException() {
        super(ErrorCode.COURSE_NOT_FOUND);
    }
}
