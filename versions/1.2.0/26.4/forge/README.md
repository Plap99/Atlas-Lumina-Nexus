# Atlas Lumina Nexus 1.1.1 — Forge 26.4

Patch for Minecraft 26.4 / Forge 67.0.4.

The generated texture provider keeps an owned copy of each source image until the texture is released. This fixes the waypoint preview and generated map textures that could show Minecraft's missing-texture pattern when the provider loaded asynchronously.

Build with `gradlew.bat clean build`.
