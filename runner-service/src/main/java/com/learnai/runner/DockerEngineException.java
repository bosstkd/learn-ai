package com.learnai.runner;

/** Moteur Docker (ou proxy du socket) injoignable ou en refus : rien n'a pu être exécuté. */
public class DockerEngineException extends RuntimeException {
    public DockerEngineException(String message) {
        super(message);
    }

    public DockerEngineException(String message, Throwable cause) {
        super(message, cause);
    }
}
