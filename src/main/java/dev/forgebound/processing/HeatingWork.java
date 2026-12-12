package dev.forgebound.processing;

/** An active heating process can accept extra progress before its normal completion tick. */
public interface HeatingWork {
    boolean advanceHeating(int ticks);
}
