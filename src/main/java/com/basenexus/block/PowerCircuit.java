package com.basenexus.block;

/**
 * 4 управляемых контура питания Ядра базы.
 * При Блэкауте все контуры отключаются; при дефиците энергии (Brownout)
 * игроки могут отключить CLIMATE или INDUSTRY, чтобы сохранить SHIELD.
 */
public enum PowerCircuit {
    SHIELD("circuit.basenexus.shield"),
    DEFENSE("circuit.basenexus.defense"),
    CLIMATE("circuit.basenexus.climate"),
    INDUSTRY("circuit.basenexus.industry");

    public final String translationKey;

    PowerCircuit(String translationKey) {
        this.translationKey = translationKey;
    }

    public int bit() {
        return 1 << ordinal();
    }
}
