package com.leatherclient.mod.browse;

// The two hotswappable kinds Browse can install: resource packs and shaders.
// BrowseState keeps a separate installed/job table per kind.
public enum BrowseKind {
    PACKS("Resource Packs", "resourcepack", "resourcepacks", ".zip", new String[]{"minecraft"}),
    SHADERS("Shaders", "shader", "shaderpacks", ".zip", new String[]{"iris", "optifine"});

    public final String label, projectType, folder, extension;
    public final String[] loaders;

    BrowseKind(String label, String projectType, String folder, String extension, String[] loaders) {
        this.label = label;
        this.projectType = projectType;
        this.folder = folder;
        this.extension = extension;
        this.loaders = loaders;
    }
}
