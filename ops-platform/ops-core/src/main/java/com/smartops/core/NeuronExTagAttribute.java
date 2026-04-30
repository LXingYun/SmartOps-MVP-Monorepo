package com.smartops.core;

public enum NeuronExTagAttribute {
    READ(0x01),
    WRITE(0x02),
    READ_WRITE(0x03),
    SUBSCRIBE(0x04),
    READ_SUBSCRIBE(0x05),
    WRITE_SUBSCRIBE(0x06),
    READ_WRITE_SUBSCRIBE(0x07);

    private final int code;

    NeuronExTagAttribute(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }
}
