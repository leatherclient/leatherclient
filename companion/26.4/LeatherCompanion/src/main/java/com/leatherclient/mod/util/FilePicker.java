package com.leatherclient.mod.util;

import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.util.function.Consumer;

// Native file picker on SDL (26.4 dropped tinyfd). The dialog is asynchronous: SDL calls back
// from the event loop with a NULL-terminated array of selected paths, so the callback object and
// the filter buffer have to outlive this call.
public final class FilePicker {
    private static SDL_DialogFileCallback activeCallback;
    private static SDL_DialogFileFilter.Buffer activeFilters;

    private FilePicker() {}

    public static void openImages(String title, Consumer<String> onPick) {
        SDL_DialogFileFilter.Buffer filters = SDL_DialogFileFilter.calloc(1);
        SDL_DialogFileCallback callback = SDL_DialogFileCallback.create((userdata, filelist, filter) -> {
            try {
                if (filelist == 0L) return; // cancelled
                long address = filelist;
                long path;
                while ((path = MemoryUtil.memGetAddress(address)) != 0L) {
                    onPick.accept(MemoryUtil.memUTF8(path));
                    address += Long.BYTES;
                }
            } finally {
                activeCallback = null;
                if (activeFilters != null) {
                    activeFilters.free();
                    activeFilters = null;
                }
            }
        });
        activeCallback = callback;
        activeFilters = filters;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            filters.name(stack.UTF8("Images and videos"))
                .pattern(stack.UTF8("*.png;*.jpg;*.jpeg;*.gif;*.webp;*.mp4"));
            SDLDialog.SDL_ShowOpenFileDialog(callback, 0L,
                Minecraft.getInstance().getWindow().handle(), filters, title, false);
        }
    }
}
