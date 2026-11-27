// SPDX-FileCopyrightText: Copyright (C) 2026 The HMCL Authors
// SPDX-License-Identifier: GPL-3.0-or-later WITH AdditionRef-HMCL
package org.jackhuang.hmcl.ui.download;

import org.jackhuang.hmcl.addon.RemoteAddon;
import org.jackhuang.hmcl.addon.mod.ModLoaderType;
import org.jackhuang.hmcl.addon.repository.ModrinthRemoteAddonRepository;
import org.jackhuang.hmcl.download.DownloadProvider;
import org.jackhuang.hmcl.game.GameInstanceID;
import org.jackhuang.hmcl.game.HMCLGameInstance;
import org.jackhuang.hmcl.game.HMCLGameLauncher;
import org.jackhuang.hmcl.game.HMCLGameRepository;
import org.jackhuang.hmcl.game.ModpackHelper;
import org.jackhuang.hmcl.modpack.Modpack;
import org.jackhuang.hmcl.modpack.modrinth.ModrinthManifest;
import org.jackhuang.hmcl.modpack.modrinth.ModrinthModpackProvider;
import org.jackhuang.hmcl.setting.DownloadProviders;
import org.jackhuang.hmcl.setting.GameDirectoryManager;
import org.jackhuang.hmcl.task.CacheFileTask;
import org.jackhuang.hmcl.task.Schedulers;
import org.jackhuang.hmcl.task.Task;
import org.jackhuang.hmcl.ui.Controllers;
import org.jackhuang.hmcl.ui.construct.MessageDialogPane;
import org.jackhuang.hmcl.ui.instances.Instances;
import org.jackhuang.hmcl.util.TaskCancellationAction;
import org.jackhuang.hmcl.util.i18n.I18n;
import org.jackhuang.hmcl.util.io.FileUtils;
import org.jackhuang.hmcl.util.platform.SystemInfo;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.zip.ZipFile;

import static org.jackhuang.hmcl.util.i18n.I18n.i18n;
import static org.jackhuang.hmcl.util.logging.Logger.LOG;

/// Installs one of the supported Fabric presets into the selected game repository.
@NotNullByDefault
public final class PresetGameInstaller {
    /// Minecraft release supported by the preset.
    public static final String GAME_VERSION = "1.21.11";

    /// Classpath location of the bundled official pack.
    private static final String OFFICIAL_PACK = "/assets/modpacks/hgwar-optimize.mrpack";

    /// The installable presets exposed by the launcher.
    public enum Preset {
        /// The recommended pack provided by Islands.
        OFFICIAL,
        /// Fabulously Optimized with the launcher-supplied Flashback mod.
        FABULOUSLY_OPTIMIZED
    }

    /// Prevents construction of this utility class.
    private PresetGameInstaller() {
    }

    /// Starts a preset installation and optionally launches the newly installed instance.
    public static void install(Preset preset, boolean launch) {
        HMCLGameRepository repository = GameDirectoryManager.getSelectedRepository();
        if (!repository.isLoaded()) {
            return;
        }

        Task<HMCLGameInstance> installation = Task.composeAsync(Schedulers.io(), () -> switch (preset) {
            case OFFICIAL -> installOfficial(repository);
            case FABULOUSLY_OPTIMIZED -> installFabulouslyOptimized(repository, DownloadProviders.getDownloadProvider());
        });
        Controllers.taskDialog(installation.whenComplete(Schedulers.javafx(),
                (@Nullable HMCLGameInstance instance, @Nullable Exception failure) -> {
                    if (instance != null && failure == null) {
                        repository.setSelectedInstance(instance);
                        if (launch) {
                            Instances.launch(instance);
                        } else {
                            Controllers.showToast(i18n("install.success"));
                        }
                    } else if (failure != null && !(failure instanceof CancellationException)) {
                        LOG.warning("Failed to install the Islands game preset", failure);
                        Controllers.dialog(I18n.localizeErrorMessage(failure), i18n("install.failed"), MessageDialogPane.MessageType.ERROR);
                    }
                }), i18n("instance.launch.empty.installing"), TaskCancellationAction.NORMAL);
    }

    /// Copies the bundled pack to a temporary archive and installs its own mod versions and overrides.
    private static Task<HMCLGameInstance> installOfficial(HMCLGameRepository repository) throws Exception {
        try (@Nullable InputStream resource = PresetGameInstaller.class.getResourceAsStream(OFFICIAL_PACK)) {
            if (resource == null) {
                throw new IOException("Missing bundled modpack " + OFFICIAL_PACK);
            }
            Path archive = Files.createTempFile("hgwar-optimize-", ".mrpack");
            // Keep the archive until the installer has finished reading its overrides.
            archive.toFile().deleteOnExit();
            try {
                Files.copy(resource, archive, StandardCopyOption.REPLACE_EXISTING);
                ModrinthManifest manifest = readFabricManifest(archive);
                @Unmodifiable List<ModrinthManifest.File> files = manifest.getFiles().stream()
                        .map(PresetGameInstaller::portableFile)
                        .toList();
                String flashbackPath = files.stream()
                        .map(ModrinthManifest.File::path)
                        .filter(path -> path.startsWith("mods/Flashback-") && path.endsWith(".jar"))
                        .findFirst()
                        .orElseThrow(() -> new IOException("The bundled modpack is missing Flashback"));
                Task<HMCLGameInstance> task = installModpack(repository, archive, manifest.withFiles(files),
                        "hgwar-optimize-" + GAME_VERSION, Path.of(flashbackPath).getFileName().toString());
                task.onDone().register(event -> deleteArchive(archive));
                return task;
            } catch (Exception e) {
                deleteArchive(archive);
                throw e;
            }
        }
    }

    /// Converts Windows separators in the bundled index to portable Modrinth paths.
    private static ModrinthManifest.File portableFile(ModrinthManifest.File file) {
        String path = file.path().replace('\\', '/');
        if (path.equals(file.path())) {
            return file;
        }
        ModrinthManifest.File portable = new ModrinthManifest.File(path, file.hashes(), file.env(),
                file.downloads(), file.fileSize(), file.remoteAddon(), file.addonQueried());
        portable.validate();
        return portable;
    }

    /// Removes the temporary copy of the embedded archive.
    private static void deleteArchive(Path archive) {
        try {
            Files.deleteIfExists(archive);
        } catch (IOException e) {
            LOG.warning("Failed to remove temporary modpack archive", e);
        }
    }

    /// Downloads the current Fabulously Optimized archive and resolves its extra Flashback file.
    private static Task<HMCLGameInstance> installFabulouslyOptimized(
            HMCLGameRepository repository, DownloadProvider provider) throws IOException {
        RemoteAddon.Version pack = latestFabricRelease(provider, "fabulously-optimized");
        RemoteAddon.Version flashback = latestFabricRelease(provider, "flashback");
        return new CacheFileTask(provider.getDownloadCandidates(pack.file().url()), requireSha1(pack.file()))
                .setName(pack.file().filename())
                .thenComposeAsync(Schedulers.io(), archive -> installWithFlashback(repository, archive, flashback.file()));
    }

    /// Reads the Modrinth index and requires the supported Minecraft release and Fabric loader.
    private static ModrinthManifest readFabricManifest(Path archive) throws Exception {
        Modpack downloadedPack = ModpackHelper.readModpackManifest(archive);
        if (!(downloadedPack.getManifest() instanceof ModrinthManifest manifest)
                || !GAME_VERSION.equals(manifest.getGameVersion())
                || !manifest.getDependencies().containsKey("fabric-loader")) {
            throw new IOException("Expected a Modrinth pack for Minecraft " + GAME_VERSION + " with Fabric");
        }
        return manifest;
    }

    /// Adds Flashback to the imported index so the Modrinth installer manages it with the pack.
    private static Task<HMCLGameInstance> installWithFlashback(
            HMCLGameRepository repository, Path archive, RemoteAddon.File file) throws Exception {
        ModrinthManifest manifest = readFabricManifest(archive);
        if (!FileUtils.isNameValid(file.filename()) || !file.filename().endsWith(".jar")) {
            throw new IOException("Invalid Flashback filename: " + file.filename());
        }
        List<ModrinthManifest.File> files = new ArrayList<>(manifest.getFiles());
        String path = "mods/" + file.filename();
        if (files.stream().noneMatch(entry -> entry.path().equals(path))) {
            ModrinthManifest.File entry = new ModrinthManifest.File(path, file.hashes(), null, List.of(file.url()), 0);
            entry.validate();
            files.add(entry);
        }

        return installModpack(repository, archive, manifest.withFiles(List.copyOf(files)),
                "Islands-" + GAME_VERSION, file.filename());
    }

    /// Installs the manifest and configures the Flashback version supplied by that preset.
    private static Task<HMCLGameInstance> installModpack(
            HMCLGameRepository repository, Path archive, ModrinthManifest manifest,
            String instanceName, String flashbackFileName) {
        Modpack modpack = ModrinthModpackProvider.createModpack(manifest);
        GameInstanceID instanceId = availableInstanceId(repository, instanceName);
        return ModpackHelper.getInstallTask(repository, archive, instanceId, modpack, null)
                .thenApplyAsync(Schedulers.io(), ignored -> {
                    HMCLGameInstance instance = repository.getInstance(instanceId);
                    configureFlashback(instance.getRunDirectory(), flashbackFileName);
                    return instance;
                });
    }

    /// Checks the downloaded Flashback JAR and enables instance-local extraction for its bundled FFmpeg.
    private static void configureFlashback(Path gameDirectory, String modFileName) throws IOException {
        @Nullable String platform = switch (SystemInfo.CURRENT_OS) {
            case WINDOWS -> "windows-x86_64";
            case LINUX -> switch (SystemInfo.SYSTEM_ARCH) {
                case X86_64 -> "linux-x86_64";
                case ARM64 -> "linux-arm64";
                case PPC64LE -> "linux-ppc64le";
                default -> null;
            };
            default -> null;
        };
        if (platform == null) {
            return;
        }

        String library = platform.startsWith("windows") ? "jniavcodec.dll" : "libjniavcodec.so";
        Path flashback = gameDirectory.resolve("mods").resolve(modFileName);
        try (ZipFile jar = new ZipFile(flashback.toFile())) {
            if (jar.getEntry("org/bytedeco/ffmpeg/" + platform + "/" + library) == null) {
                throw new IOException("The installed Flashback build has no bundled FFmpeg library for " + platform);
            }
        }
        Files.createDirectories(HMCLGameLauncher.flashbackNativeCache(gameDirectory));
    }

    /// Finds the newest public release for the preset's game version and mod loader.
    private static RemoteAddon.Version latestFabricRelease(DownloadProvider provider, String project) throws IOException {
        return ModrinthRemoteAddonRepository.getInstance().getRemoteVersionsById(provider, project)
                .filter(version -> version.versionType() == RemoteAddon.VersionType.Release)
                .filter(version -> version.gameVersions().contains(GAME_VERSION))
                .filter(version -> version.loaders().stream().anyMatch(loader -> loader.type() == ModLoaderType.FABRIC))
                .max(Comparator.comparing(RemoteAddon.Version::datePublished))
                .orElseThrow(() -> new IOException("No Fabric release for " + project + " on Minecraft " + GAME_VERSION));
    }

    /// Returns the SHA-1 used to verify the cached modpack archive.
    private static String requireSha1(RemoteAddon.File file) throws IOException {
        @Nullable String sha1 = file.hashes().get("sha1");
        if (sha1 == null) {
            throw new IOException("Missing SHA-1 for " + file.filename());
        }
        return sha1;
    }

    /// Finds a free instance name without replacing any existing installation.
    private static GameInstanceID availableInstanceId(HMCLGameRepository repository, String instanceName) {
        String name = instanceName;
        for (int suffix = 2; repository.instanceIdConflicts(name); suffix++) {
            name = instanceName + "-" + suffix;
        }
        return new GameInstanceID(name);
    }
}
