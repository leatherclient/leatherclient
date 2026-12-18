; Installers built with the old Tauri bundler (1.0.8 and earlier) treated each resource target
; as a directory, so they left folders named e.g. "assets\mods\1.8.9\LeatherCompanion.jar\" with
; the real jar nested inside. A newer installer then fails with "Error opening file for writing"
; because it tries to write a file where that folder already exists. Remove those stale folders
; before any files are copied. RMDir only ever removes directories, so a real jar file at the
; same path is left untouched.

!macro LEATHER_REMOVE_STALE_RESOURCE_DIR path
  IfFileExists "${path}\*.*" 0 +2
    RMDir /r "${path}"
!macroend

!macro NSIS_HOOK_PREINSTALL
  !insertmacro LEATHER_REMOVE_STALE_RESOURCE_DIR "$INSTDIR\assets\mods\1.8.9\LeatherCompanion.jar"
  !insertmacro LEATHER_REMOVE_STALE_RESOURCE_DIR "$INSTDIR\assets\mods\1.21.1\LeatherCompanion.jar"
  !insertmacro LEATHER_REMOVE_STALE_RESOURCE_DIR "$INSTDIR\assets\mods\26.2\LeatherCompanion.jar"
  !insertmacro LEATHER_REMOVE_STALE_RESOURCE_DIR "$INSTDIR\assets\mods\bridge\LeatherBridge-1.8.9.jar"
  !insertmacro LEATHER_REMOVE_STALE_RESOURCE_DIR "$INSTDIR\assets\mods\bridge\LeatherBridge.jar"
  !insertmacro LEATHER_REMOVE_STALE_RESOURCE_DIR "$INSTDIR\assets\mods\versions.json"
!macroend
