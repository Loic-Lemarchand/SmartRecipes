package com.smartrecipes.shared.domain.model

/** Visibilité d'une recette (design §3.1, §3.2). En V1, seule PRIVATE est écrite. */
enum class Visibility { PRIVATE, UNLISTED, PUBLIC }

/** Origine d'une recette (design §3.1). Immuable après création (trigger serveur §4.2). */
enum class Origin { CREATED, IMPORTED, FORKED }

/** Niveau de difficulté d'une recette. */
enum class Difficulty { EASY, MEDIUM, HARD }

/** Régimes alimentaires (filtres de bibliothèque, préférences). */
enum class DietFlag { VEGETARIAN, VEGAN, GLUTEN_FREE, LACTOSE_FREE, NUT_FREE, PORK_FREE }

/** Système d'unités préféré pour l'affichage et la conversion à l'import (design §10.4). */
enum class UnitSystem { METRIC, IMPERIAL }

/** Grandeur physique d'une unité (design §10.4). */
enum class Dimension { MASS, VOLUME, COUNT }

/**
 * Unités canoniques (design §10.4). MASS en base g, VOLUME en base ml, COUNT non convertibles.
 */
enum class UnitCode(val dimension: Dimension, val baseFactor: Double) {
    // MASS (base : gramme)
    G(Dimension.MASS, 1.0),
    KG(Dimension.MASS, 1000.0),
    MG(Dimension.MASS, 0.001),
    OZ(Dimension.MASS, 28.3495),
    LB(Dimension.MASS, 453.592),

    // VOLUME (base : millilitre)
    ML(Dimension.VOLUME, 1.0),
    CL(Dimension.VOLUME, 10.0),
    DL(Dimension.VOLUME, 100.0),
    L(Dimension.VOLUME, 1000.0),
    TSP(Dimension.VOLUME, 5.0),
    TBSP(Dimension.VOLUME, 15.0),
    CUP(Dimension.VOLUME, 240.0),
    FL_OZ(Dimension.VOLUME, 29.5735),

    // COUNT (chacune distincte, non convertible)
    PIECE(Dimension.COUNT, 1.0),
    CLOVE(Dimension.COUNT, 1.0),
    SLICE(Dimension.COUNT, 1.0),
    PACKET(Dimension.COUNT, 1.0),
    BUNCH(Dimension.COUNT, 1.0),
    CAN(Dimension.COUNT, 1.0),
    PINCH(Dimension.COUNT, 1.0),
}

/**
 * Rayons de magasin pour la liste de courses (design §11.6). L'ordre de déclaration est l'ordre
 * d'affichage.
 */
enum class Aisle {
    PRODUCE,
    MEAT_FISH,
    DAIRY,
    BAKERY,
    GROCERY,
    SPICES,
    FROZEN,
    DRINKS,
    HOUSEHOLD,
    OTHER,
}

/** État de synchronisation exposé à l'UI (design §7.7). */
enum class SyncStatus { SYNCED, PENDING, OFFLINE, ERROR }
