package io.github.arnebdt.cimnemom.converter;

/**
 * The numbers of the conversion rules. The text of each rule, its source and its assumptions are in
 * docs/conversion-rules.md. A test compares the two lists.
 */
public enum Rule {
    H1, H2, H3, H4, H5, H6, H7, H8, H9, H10, H11, H12, H13, H14, H15, H16,
    I1, I2, I3, I4, I5, I6, I7, I8,
    M1, M2, M3, M4, M5, M6, M7, M8, M9,
    P1, P2, P3, P4, P5,
    L1, L2, L3, L4, L5, L6, L7,
    R1, R2, R3, R4, R5, R6, R7, R8, R9, R10, R11, R12, R13, R14, R15,
    G1, G2, G3, G4, G5,
    E1, E2, E3, E4, E5, E6, E7, E8, E9, E10, E11, E12, E13,
    T1, T2, T3, T4, T5, T6, T7, T8, T9, T10,
    B1, B2, B3, B4, B5, B6, B7,
    V1, V2, V3, V4, V5, V6, V7,
    Z1, Z2,
    U1, U2, U3, U4, U5, U6,
    D1, D2, D3, D4,
    S1, S2, S3, S4, S5, S6,
    Y1, Y2, Y3, Y4, Y5,
    C1, C2, C3, C4, C5;

    /** The version of all rules together. Each change of a result increases it. It is a part of each new model identifier. */
    public static final int VERSION = 1;
}
