package dev.goreclient.port1710.studio;

/** Independent render-view angles; the actor's own interpolation fields stay vanilla. */
final class FreelookCamera {
    private Object owner;
    private Object renderOwner;
    private float yaw, pitch;

    void hold(Object player, float playerYaw, float playerPitch) {
        if (owner == player) return;
        owner = player;
        yaw = playerYaw;
        pitch = playerPitch;
    }

    boolean heldBy(Object player) {
        return player != null && player == owner;
    }

    boolean isView(Object view) {
        return view != null && view == renderOwner;
    }

    boolean move(Object player, float dx, float dy, float sensitivity) {
        if (player == null || player != owner) return false;
        yaw += dx * sensitivity;
        pitch = Math.max(-90, Math.min(90, pitch - dy * sensitivity));
        return true;
    }

    Object enterRender(Object player) {
        Object previous = renderOwner;
        renderOwner = owner == player ? player : null;
        return previous;
    }

    void exitRender(Object previous) {
        renderOwner = previous;
    }

    float yaw(Object view, float vanilla) {
        return isView(view) ? yaw : vanilla;
    }

    float pitch(Object view, float vanilla) {
        return isView(view) ? pitch : vanilla;
    }
}
