package net.fabricmc.fabric.api.client.rendering.v1;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import java.util.concurrent.CopyOnWriteArrayList;

public interface HudRenderCallback {
    void onHudRender(DrawContext drawContext, RenderTickCounter tickCounter);

    /** Real event bus - replaces the previous no-op DummyEvent. */
    class Event {
        private final CopyOnWriteArrayList<HudRenderCallback> listeners = new CopyOnWriteArrayList<>();

        public void register(HudRenderCallback listener) {
            if (listener != null) listeners.add(listener);
        }

        /** Call once per render frame from InGameHudMixin. */
        public void invoker(DrawContext context, RenderTickCounter tickCounter) {
            for (HudRenderCallback cb : listeners) {
                try { cb.onHudRender(context, tickCounter); } catch (Throwable ignored) {}
            }
        }
    }

    Event EVENT = new Event();
}
