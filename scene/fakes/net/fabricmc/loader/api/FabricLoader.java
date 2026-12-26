package net.fabricmc.loader.api;
public interface FabricLoader { static FabricLoader getInstance() { return () -> java.nio.file.Path.of(System.getProperty("config")); } java.nio.file.Path getConfigDir(); default boolean isModLoaded(String id) { return Boolean.getBoolean("mod." + id); } }
