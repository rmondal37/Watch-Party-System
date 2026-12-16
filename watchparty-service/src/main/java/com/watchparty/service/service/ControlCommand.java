package com.watchparty.service.service;

/** Host playback command sent over the WebSocket. {@code positionMs} is the host player's position. */
public record ControlCommand(Action action, Long positionMs) {
    public enum Action {
        START,
        PLAY,
        PAUSE,
        SEEK,
        END
    }
}
