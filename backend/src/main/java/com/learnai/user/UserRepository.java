package com.learnai.user;

import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface UserRepository extends MongoRepository<User, String> {

    Optional<User> findByEmail(String email);

    Optional<User> findByVerificationTokenHash(String verificationTokenHash);

    boolean existsByEmail(String email);
}
