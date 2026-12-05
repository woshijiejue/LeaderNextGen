package cn.leader.event.impl;

import cn.leader.event.base.Event;

public class EarlyPlaceEvent extends Event {

    private final float yaw;
    private final float pitch;
    private boolean placed;

    public EarlyPlaceEvent(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
    }

    public float getYaw() {
        return this.yaw;
    }

    public float getPitch() {
        return this.pitch;
    }

    public boolean isPlaced() {
        return this.placed;
    }

    public void setPlaced(boolean value) {
        this.placed = value;
    }

    public void markPlaced() {
        this.placed = true;
    }
}
