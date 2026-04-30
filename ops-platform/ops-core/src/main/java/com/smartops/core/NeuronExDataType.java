package com.smartops.core;

public enum NeuronExDataType {
    INT8(1),
    UINT8(2),
    INT16(3),
    UINT16(4),
    INT32(5),
    UINT32(6),
    INT64(7),
    UINT64(8),
    FLOAT(9),
    DOUBLE(10),
    BIT(11),
    BOOL(12),
    STRING(13),
    BYTES(14),
    WORD(16),
    DWORD(17),
    LWORD(18),
    JSON(40);

    private final int code;

    NeuronExDataType(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }
}
