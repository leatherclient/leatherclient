/// Kept in the compiled binary (`#[used]`) regardless of optimization level.
#[used]
static LEATHER_NOTICE: &str = "Licensed under the DogeGage Source Available License v1.0 (see LICENSE.txt).";

/// Classify the exception section, never incidental crash-report system details.
pub fn diagnose(text: &str) -> &'static str {
    let exception_section = text
        .split("-- Head --")
        .next()
        .unwrap_or(text)
        .split("-- System Details --")
        .next()
        .unwrap_or(text);
    let primary = exception_section
        .lines()
        .rev()
        .find_map(|line| line.split_once("Caused by:").map(|(_, cause)| cause.trim()));
    if let Some(cause) = primary {
        if let Some(diagnosis) = classify(cause) {
            return diagnosis;
        }
    }
    // The deepest cause may lack detail (e.g. a generic RuntimeException), so retain
    // the enclosing exception context. Do not match loader stack frames as errors.
    classify(exception_section).unwrap_or(
        "Unrecognized crash. Check the final exception and its 'Caused by' chain in the saved report or instance console.")
}

pub fn diagnose_console(text: &str) -> &'static str {
    if let Some(start) = text.rfind("/FATAL]") {
        return diagnose(&text[start..]);
    }
    // A recoverable network warning earlier in the session is not proof of what
    // caused a later unexplained process exit. Require a fatal/startup exception.
    for line in text.lines().rev() {
        let candidate = line.trim().trim_start_matches("[ERROR]").trim();
        if candidate.starts_with("Exception in thread")
            || candidate.starts_with("Error:")
            || (candidate.starts_with("java.")
                && (candidate.contains("Exception") || candidate.contains("Error")))
            || candidate.contains("A fatal error has been detected by the Java Runtime")
        {
            if let Some(start) = text.rfind(line) {
                return diagnose(&text[start..]);
            }
        }
    }
    diagnose("")
}

fn classify(text: &str) -> Option<&'static str> {
    let text = text.to_ascii_lowercase();
    let rules: &[(&[&str], &str)] = &[
        (&["nosuchmethoderror", "nosuchfielderror", "abstractmethoderror", "incompatibleclasschangeerror", "illegalaccesserror"],
         "Mod/API version mismatch: a mod calls a method or field unavailable in this Minecraft build. Use matching Minecraft, loader, mod and Bridge versions."),
        (&["unsupportedclassversionerror", "compiled by a more recent version of the java runtime", "unsupported class file major version"],
         "Java version mismatch: this game or mod requires a newer Java runtime. Select the Java version required by this Minecraft/mod release."),
        (&["mixinapplyerror", "mixintransformererror", "invalidmixinexception", "invalidinjectionexception", "injectionerror", "critical injection failure", "mixin apply failed"],
         "Mixin compatibility failure: a mod's patch could not apply. Check the named mixin/mod, supported Minecraft version and conflicting mods."),
        (&["incompatiblemodexception", "incompatible mods found", "mod resolution encountered an incompatible mod set", "requires version", "duplicate mod", "found duplicate mods"],
         "Loader dependency conflict: missing, duplicate or incompatible mods. Follow the loader's dependency list and match each mod to this Minecraft/loader version."),
        (&["noclassdeffounderror", "classnotfoundexception", "could not find or load main class"],
         "Missing runtime class or library. Check the named class, mod dependencies, loader installation and downloaded libraries."),
        (&["outofmemoryerror: direct buffer", "cannot reserve", "direct buffer memory"],
         "Native/direct-buffer memory exhausted. Close other memory-heavy apps and review JVM memory settings; increasing heap alone may make this worse."),
        (&["unable to create native thread", "out of swap space", "native memory allocation", "could not reserve enough space", "insufficient memory for the java runtime"],
         "The JVM could not obtain system memory or threads. Close other apps and lower excessive allocated heap; check available RAM/pagefile."),
        (&["outofmemoryerror", "java heap space", "gc overhead limit exceeded"],
         "Java heap exhausted. Increase allocated memory within available system RAM, reduce heavy mods/resource packs, or investigate a memory leak."),
        (&["stackoverflowerror"],
         "Stack overflow: code recursed too deeply. Check the repeating stack frames for the responsible mod; RAM allocation usually will not fix this."),
        (&["zipexception", "invalid loc header", "zip end header not found", "invalid or corrupt jarfile", "invalid jar", "checksum mismatch", "hash mismatch"],
         "Corrupt or incomplete download. Re-download the named JAR/library and verify its hash; preserve worlds and configs."),
        (&["accessdeniedexception", "permission denied", "access is denied", "used by another process", "being used by another process"],
         "File permission or lock problem. Close other game processes and check access to the named instance file and any antivirus quarantine."),
        (&["no space left on device", "disk full", "not enough space on the disk"],
         "Disk space exhausted. Free space on the instance/download drive and retry the interrupted operation."),
        (&["could not create the java virtual machine", "unrecognized vm option", "unrecognized option:", "invalid maximum heap size", "initial heap size set to a larger value"],
         "Invalid JVM launch settings. Check custom Java arguments, heap limits and the selected Java executable."),
        (&["unsatisfiedlinkerror", "cannot load 64-bit", "can't load amd 64-bit", "wrong elf class", "incompatible architecture", "not a valid win32 application"],
         "Native library loading failed. Match Java and natives to the OS/CPU architecture and re-download the named native library."),
        (&["glfw error 65542", "wgl: the driver does not appear to support opengl", "pixel format not accelerated", "failed to create the opengl context", "could not create opengl context", "lwjglexception"],
         "Graphics/native initialization failed. Check the specific GLFW/LWJGL error, supported GPU/driver and whether the correct GPU is selected."),
        (&["exception_access_violation", "sigsegv", "sigbus", "a fatal error has been detected by the java runtime"],
         "Native JVM crash. Inspect the hs_err report's 'Problematic frame' for the driver/native library involved; verify Java, natives and GPU drivers."),
        (&["sslhandshakeexception", "pkix path building failed", "certificateexpiredexception", "certificate_unknown"],
         "TLS/certificate validation failed. Check the system clock and Java certificate store/runtime. Do not disable certificate verification."),
        (&["unknownhostexception", "name or service not known", "temporary failure in name resolution"],
         "DNS lookup failed. Check connectivity and DNS for the named host."),
        (&["sockettimeoutexception", "connectexception", "connection refused", "connection reset", "network is unreachable"],
         "Network connection failed or timed out. Check the named endpoint, connectivity and service availability."),
        (&["error code: 1010", "error code: 1020", "cloudflare ray id", "cf-mitigated"],
         "A network request was blocked by the site's access/security rules. Inspect the endpoint and response; check the service's rules for this client."),
        (&["http 401", "invalid or missing game token", "invalid session", "failed to verify username", "authentication servers are down"],
         "Authentication/session failure. Re-sign in to the relevant Minecraft or Leather account and check authentication service availability."),
        (&["http 403", "response code: 403"],
         "The server refused the request (403). Check account permissions and the response body; this can also come from a proxy/security rule."),
        (&["http 429", "response code: 429", "too many requests"],
         "The service rate-limited requests. Wait before retrying and check for a repeated request/reconnect loop."),
        (&["jsonsyntaxexception", "jsonparseexception", "malformedjsonexception", "toml parsing error"],
         "Malformed configuration or service response. Check the named file/response; back up custom settings before repairing it."),
        (&["reportedexception: ticking entity", "description: ticking entity", "description: ticking block entity", "exception ticking world"],
         "World/entity ticking failure. Back up the world, identify the entity/block/mod in the report and test compatible mod versions before changing world data."),
        (&["nullpointerexception"],
         "Code used a missing/null value. The stack trace identifies the affected mod or game feature; check its version and configuration."),
        (&["classcastexception"],
         "Code received an unexpected object type. Check the named mod and conflicts or mismatched versions."),
        (&["indexoutofboundsexception", "arrayindexoutofboundsexception", "concurrentmodificationexception"],
         "A mod/game data-handling error occurred. Check the first relevant stack frame, affected feature and compatible mod versions."),
        (&["could not execute entrypoint stage", "exceptionininitializererror"],
         "Mod initialization failed. Inspect the deepest 'Caused by' exception and the named mod's dependencies/version."),
    ];
    rules.iter().find_map(|(patterns, diagnosis)| {
        patterns
            .iter()
            .any(|pattern| text.contains(&pattern.to_ascii_lowercase()))
            .then_some(*diagnosis)
    })
}

#[cfg(test)]
mod tests {
    use super::diagnose;

    #[test]
    fn prioritizes_real_causes_over_report_details_and_loader_frames() {
        assert!(diagnose("RuntimeException: Could not execute entrypoint stage\nCaused by: java.lang.NoSuchMethodError: Identifier.of\n-- System Details --\nOpenGL: No OpenGL context found").contains("Mod/API"));
        assert!(diagnose("RuntimeException\nCaused by: MixinApplyError\nCaused by: ClassNotFoundException: dependency").contains("Missing runtime"));
        assert!(diagnose(
            "Unexpected failure\nat net.fabricmc.loader.Main\n-- System Details --\nOpenGL: NVIDIA"
        )
        .contains("Unrecognized"));
        assert!(diagnose(
            "NullPointerException: x\nat net.fabricmc.loader.Main\n-- Head --\nOpenGL failed"
        )
        .contains("missing/null"));
        assert!(super::diagnose_console(
            "[SSE/ERROR]: HTTP 403\n[System] Game exited with status 1"
        )
        .contains("Unrecognized"));
        assert!(super::diagnose_console(
            "[SSE/ERROR]: HTTP 403\n[Client/FATAL]: Crash\njava.lang.NoSuchMethodError: test"
        )
        .contains("Mod/API"));
        assert!(
            super::diagnose_console("Error: Could not find or load main class Main")
                .contains("Missing runtime")
        );
    }

    #[test]
    fn recognizes_distinct_failures_without_prescribing_heap_for_every_memory_error() {
        let cases = [
            ("UnsupportedClassVersionError", "Java version"),
            ("OutOfMemoryError: Java heap space", "Java heap"),
            ("OutOfMemoryError: Direct buffer memory", "Native/direct"),
            (
                "OutOfMemoryError: unable to create native thread",
                "system memory",
            ),
            ("MixinApplyError", "Mixin"),
            ("Duplicate mod", "dependency"),
            ("ZipException: zip END header not found", "Corrupt"),
            ("AccessDeniedException", "permission"),
            ("No space left on device", "Disk"),
            ("Unrecognized VM option", "JVM launch"),
            ("UnsatisfiedLinkError", "Native library"),
            ("GLFW error 65542", "Graphics"),
            ("EXCEPTION_ACCESS_VIOLATION", "Native JVM"),
            ("SSLHandshakeException", "TLS"),
            ("UnknownHostException", "DNS"),
            ("SocketTimeoutException", "Network"),
            ("error code: 1010", "blocked"),
            ("HTTP 401", "Authentication"),
            ("HTTP 403", "refused"),
            ("HTTP 429", "rate-limited"),
            ("JsonSyntaxException", "Malformed"),
            ("Description: Ticking entity", "World/entity"),
            ("StackOverflowError", "Stack overflow"),
            ("ClassCastException", "object type"),
            ("ConcurrentModificationException", "data-handling"),
            ("Could not execute entrypoint stage", "initialization"),
            ("", "Unrecognized"),
        ];
        for (input, expected) in cases {
            assert!(
                diagnose(input).contains(expected),
                "{input}: {}",
                diagnose(input)
            );
        }
    }
}
