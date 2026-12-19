package com.sleekydz86.core.security.keycheck;

public class KeyIntegrityException extends RuntimeException {

    private final KeyIntegrityState state;

    public KeyIntegrityException(KeyIntegrityState state) {
        super("암호화 키 검증을 통과하지 못해 개인정보 처리를 차단했습니다. 상태=" + state);
        this.state = state;
    }

    public KeyIntegrityState getState() {
        return state;
    }
}
