package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Story #250 : lecture de l'erreur Python (type, ligne, message) dans la sortie d'erreur de python-runner/run.py. */
class PythonErrorTest {

    @Test
    void aSyntaxErrorGivesItsTypeLineAndMessage() {
        PythonError error = PythonError.parse(
                "  File \"<learner>\", line 4\n    if x\n        ^\nSyntaxError: expected ':'\n");
        assertThat(error).isEqualTo(new PythonError("SyntaxError", 4, "expected ':'"));
    }

    @Test
    void aRuntimeErrorGivesTheLastLineOfTheLearnerCode() {
        PythonError error = PythonError.parse("Traceback (most recent call last):\n"
                + "  File \"<learner>\", line 5, in <module>\n  File \"<learner>\", line 2, in f\n"
                + "KeyError: 'missing é'\n");
        assertThat(error).isEqualTo(new PythonError("KeyError", 2, "'missing é'"));
        assertThat(PythonError.parse("Traceback (most recent call last):\n  File \"<learner>\", line 1, in <module>\n"
                + "StopIteration\n")).isEqualTo(new PythonError("StopIteration", 1, ""));
        assertThat(PythonError.parse("IndentationError: unexpected indent"))
                .isEqualTo(new PythonError("IndentationError", null, "unexpected indent"));
    }

    @Test
    void anOrdinaryStderrIsNotAnError() {
        assertThat(PythonError.parse("")).isNull();
        assertThat(PythonError.parse(null)).isNull();
        assertThat(PythonError.parse("just a warning on stderr\n")).isNull();
    }
}
