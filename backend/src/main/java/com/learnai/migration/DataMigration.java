package com.learnai.migration;

/**
 * Migration de données exécutée une seule fois par base ({@link DataMigrationRunner}, journal
 * {@code schema_migrations}). Doit rester idempotente (une interruption avant l'inscription au journal la
 * fait rejouer au démarrage suivant). Identifiant stable, préfixé par un numéro d'ordre ({@code 001-...}) :
 * les migrations s'exécutent dans l'ordre croissant des identifiants.
 * Retrait : une migration peut être supprimée du code quand tous les environnements l'ont inscrite au journal
 * (voir {@link DataMigrationRunner#applied()} et docs/03-architecture.md).
 */
public interface DataMigration {

    String id();

    /** @return nombre de documents modifiés */
    int migrate();
}
