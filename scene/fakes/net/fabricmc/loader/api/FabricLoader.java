package net.fabricmc.loader.api;
public interface FabricLoader { static FabricLoader getInstance() { return () -> java.nio.file.Path.of(System.getProperty("config")); } java.nio.file.Path getConfigDir(); }
