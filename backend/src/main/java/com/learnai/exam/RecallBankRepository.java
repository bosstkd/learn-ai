package com.learnai.exam;

import org.springframework.data.mongodb.repository.MongoRepository;

/** Banques de rappel en base (story #111). */
public interface RecallBankRepository extends MongoRepository<RecallBankEntry, String> {
}
