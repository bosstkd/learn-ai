package com.learnai.support;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Story #157 : classe de base des tests d'intégration SANS configuration propre. Spring ne réutilise un contexte
 * que pour des configurations identiques ; une méthode {@code @DynamicPropertySource} déclarée dans chaque classe
 * rendait chaque configuration unique (un démarrage par classe). Les classes qui héritent d'ici partagent UN contexte
 * (base MongoDB en mémoire commune {@code learnai-test}, comme avant). Conséquence : un test qui modifie un bean
 * (horloge, champ remplacé par {@code ReflectionTestUtils}, cache) DOIT le rétablir (finally ou {@code @AfterEach}).
 * Une classe qui a besoin d'autres propriétés, d'espions ({@code @MockitoSpyBean}) ou d'une configuration imbriquée
 * garde ses annotations (contexte propre). Garde : {@code SharedContextGuardTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class SharedContextIntegrationTest {

    @DynamicPropertySource
    static void sharedMongo(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }
}
