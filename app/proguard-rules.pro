# kotlinx.serialization and Compose ship their own consumer rules.
# Nothing here is reached by reflection except framework classes (StatusBarManager),
# which R8 never touches.
-dontwarn org.jetbrains.annotations.**
