// SPDX-FileCopyrightText: Copyright (C) 2021 The HMCL Authors
// SPDX-License-Identifier: GPL-3.0-or-later WITH AdditionRef-HMCL
package org.jackhuang.hmcl.ui.download;

import com.jfoenix.controls.JFXButton;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import org.jackhuang.hmcl.addon.RemoteAddon;
import org.jackhuang.hmcl.download.DownloadProvider;
import org.jackhuang.hmcl.game.GameComponentType;
import org.jackhuang.hmcl.game.GameInstanceID;
import org.jackhuang.hmcl.game.HMCLGameInstance;
import org.jackhuang.hmcl.game.HMCLGameRepository;
import org.jackhuang.hmcl.setting.GameDirectoryManager;
import org.jackhuang.hmcl.task.FileDownloadTask;
import org.jackhuang.hmcl.task.Schedulers;
import org.jackhuang.hmcl.task.Task;
import org.jackhuang.hmcl.ui.Controllers;
import org.jackhuang.hmcl.ui.FXUtils;
import org.jackhuang.hmcl.ui.InstallerItem;
import org.jackhuang.hmcl.ui.SVG;
import org.jackhuang.hmcl.ui.WeakListenerHolder;
import org.jackhuang.hmcl.ui.animation.TransitionPane;
import org.jackhuang.hmcl.ui.construct.MessageDialogPane;
import org.jackhuang.hmcl.ui.construct.TabController;
import org.jackhuang.hmcl.ui.construct.TabItem;
import org.jackhuang.hmcl.ui.construct.Validator;
import org.jackhuang.hmcl.ui.decorator.DecoratorAnimatedPage;
import org.jackhuang.hmcl.ui.decorator.DecoratorPage;
import org.jackhuang.hmcl.ui.instances.DownloadListPage;
import org.jackhuang.hmcl.ui.instances.HMCLLocalizedDownloadListPage;
import org.jackhuang.hmcl.ui.instances.Instances;
import org.jackhuang.hmcl.util.FileNameSet;
import org.jackhuang.hmcl.util.TaskCancellationAction;
import org.jackhuang.hmcl.util.i18n.I18n;
import org.jackhuang.hmcl.util.io.FileUtils;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

import static org.jackhuang.hmcl.ui.FXUtils.runInFX;
import static org.jackhuang.hmcl.util.i18n.I18n.i18n;
import static org.jackhuang.hmcl.util.logging.Logger.LOG;

public class DownloadPage extends DecoratorAnimatedPage implements DecoratorPage {
    public static final org.jackhuang.hmcl.ui.instances.DownloadPage.DownloadCallback FOR_MOD =
            (downloadProvider, repository, version, mod, file) -> download(downloadProvider, repository, version, file, "mods");
    public static final org.jackhuang.hmcl.ui.instances.DownloadPage.DownloadCallback FOR_RESOURCE_PACK =
            (downloadProvider, repository, version, pack, file) -> download(downloadProvider, repository, version, file, "resourcepacks");
    public static final org.jackhuang.hmcl.ui.instances.DownloadPage.DownloadCallback FOR_SHADER =
            (downloadProvider, repository, version, shader, file) -> download(downloadProvider, repository, version, file, "shaderpacks");

    private final ReadOnlyObjectWrapper<DecoratorPage.State> state = new ReadOnlyObjectWrapper<>(DecoratorPage.State.fromTitle(i18n("download"), -1));
    /// Manages tab selection and content transitions independently of the sidebar.
    private final TabController tabController;
    /// The tab for installing the preset game.
    private final TabItem<VBox> newGameTab;
    /// The tab for browsing and importing modpacks.
    private final TabItem<DownloadListPage> modpackTab;
    /// The tab for browsing downloadable mods.
    private final TabItem<DownloadListPage> modTab;
    /// The tab for browsing downloadable resource packs.
    private final TabItem<DownloadListPage> resourcePackTab;
    /// The tab for browsing downloadable shader packs.
    private final TabItem<DownloadListPage> shaderTab;
    private final TransitionPane transitionPane = new TransitionPane();

    private WeakListenerHolder listenerHolder;

    /// Creates the download tabs and fills the shared navigation sidebar.
    public DownloadPage() {
        this(null);
    }

    /// Creates download navigation, optionally targeting an existing instance for modpack installation.
    public DownloadPage(@Nullable GameInstanceID uploadInstance) {
        this.newGameTab = new TabItem<>(DownloadPage::createGameInstallPane);
        this.modpackTab = newDownloadListTab(() -> {
            DownloadListPage page = HMCLLocalizedDownloadListPage.ofModPack((downloadProvider, repository, __, modpack, file) -> {
                Instances.downloadModpackImpl(downloadProvider, repository, uploadInstance, modpack, file);
            }, false);

            JFXButton installLocalModpackButton = FXUtils.newRaisedButton(i18n("install.modpack"));
            installLocalModpackButton.setOnAction(e -> Instances.importModpack());

            page.getActions().add(installLocalModpackButton);
            return page;
        });
        this.modTab = newDownloadListTab(() -> HMCLLocalizedDownloadListPage.ofMod(FOR_MOD, true));
        this.resourcePackTab = newDownloadListTab(() -> HMCLLocalizedDownloadListPage.ofResourcePack(FOR_RESOURCE_PACK, true));
        this.shaderTab = newDownloadListTab(() -> HMCLLocalizedDownloadListPage.ofShaderPack(FOR_SHADER, true));

        this.tabController = new TabController(transitionPane,
                newGameTab,
                modpackTab,
                modTab,
                resourcePackTab,
                shaderTab
        );

        GameDirectoryManager.registerVersionsListener(this::loadVersions);

        tabController.selectTab(newGameTab);

        getSidebar()
                .startCategory(i18n("download.game").toUpperCase(Locale.ROOT))
                .addNavigationDrawerTab(tabController, newGameTab, i18n("game"), SVG.STADIA_CONTROLLER, SVG.STADIA_CONTROLLER_FILL)
                .startCategory(i18n("download.content").toUpperCase(Locale.ROOT))
                .addNavigationDrawerTab(tabController, resourcePackTab, i18n("resourcepack"), SVG.TEXTURE)
                .addNavigationDrawerTab(tabController, shaderTab, i18n("download.shader"), SVG.WB_SUNNY, SVG.WB_SUNNY_FILL);

        setContent(transitionPane);
    }

    /// Places the version card and both preset choices at the top of the game tab.
    private static VBox createGameInstallPane() {
        InstallerItem game = new InstallerItem(GameComponentType.GAME, InstallerItem.Style.CARD);
        game.resolvedStateProperty().set(new InstallerItem.InstalledState(PresetGameInstaller.GAME_VERSION, false, false));
        FXUtils.setLimitWidth(game, 152);

        FlowPane presets = new FlowPane(12, 12,
                createPresetCard(i18n("islands.install.official"), i18n("islands.install.official.recommended"),
                        PresetGameInstaller.Preset.OFFICIAL),
                createPresetCard(i18n("islands.install.fabulously_optimized"), "Fabric",
                        PresetGameInstaller.Preset.FABULOUSLY_OPTIMIZED));
        VBox content = new VBox(12, game, presets);
        content.setAlignment(Pos.TOP_LEFT);
        content.setPadding(new Insets(16));
        return content;
    }

    /// Creates a compact card for a single install preset.
    private static VBox createPresetCard(String title, String subtitle, PresetGameInstaller.Preset preset) {
        Label name = new Label(title);
        name.getStyleClass().add("bold");
        name.setWrapText(true);
        Label detail = new Label(subtitle);
        detail.setWrapText(true);
        JFXButton install = FXUtils.newRaisedButton(i18n("button.install"));
        install.setAccessibleText(i18n("islands.install.preset", title));
        FXUtils.setOnActionWithCooldown(install, () -> PresetGameInstaller.install(preset, false));

        VBox card = new VBox(8, name, detail, install);
        card.getStyleClass().add("card");
        card.setPrefWidth(218);
        card.setPadding(new Insets(12));
        return card;
    }

    private static TabItem<DownloadListPage> newDownloadListTab(Supplier<DownloadListPage> pageSupplier) {
        return new TabItem<>(() -> {
            DownloadListPage page = pageSupplier.get();
            page.loadInstance(HMCLGameInstance.Optional.empty(GameDirectoryManager.getSelectedRepository()));
            return page;
        });
    }

    public static void download(DownloadProvider downloadProvider, HMCLGameRepository repository, @Nullable GameInstanceID instanceId, RemoteAddon.Version file, String subdirectoryName) {
        @Nullable HMCLGameInstance instance = instanceId != null
                ? repository.findInstance(instanceId)
                : repository.getSelectedInstance();
        Path runDirectory = instance != null ? instance.getRunDirectory() : repository.getBaseDirectory();

        var targetPath = runDirectory.resolve(subdirectoryName);

        FileNameSet existingPaths;
        try {
            existingPaths = FileNameSet.list(targetPath, null);
        } catch (Exception e) {
            LOG.warning("Failed to list folders in " + targetPath, e);
            existingPaths = new FileNameSet(false);
        }

        Controllers.prompt(i18n("archive.file.name"), (result, handler) -> {
            Path dest = targetPath.resolve(result);

            Controllers.taskDialog(Task.composeAsync(() -> {
                var task = new FileDownloadTask(downloadProvider.getDownloadCandidates(file.file().url()), dest);
                task.setName(file.name());
                return task;
            }).whenComplete(Schedulers.javafx(), exception -> {
                if (exception != null) {
                    if (!(exception instanceof CancellationException)) {
                        Controllers.dialog(I18n.localizeErrorMessage(exception), i18n("install.failed.downloading"), MessageDialogPane.MessageType.ERROR);
                    }
                } else {
                    Controllers.showToast(i18n("install.success"));
                }
            }), i18n("message.downloading.file", result), TaskCancellationAction.NORMAL);
            handler.resolve();
        }, file.file().filename(), new Validator(i18n("install.new_game.malformed"), FileUtils::isNameValid), new Validator(i18n("game_directory.already_exists"), existingPaths::notContains));

    }

    private void loadVersions(HMCLGameRepository repository) {
        listenerHolder = new WeakListenerHolder();
        runInFX(() -> {
            if (repository.getGameDirectory() == GameDirectoryManager.getSelectedGameDirectory()) {
                listenerHolder.add(FXUtils.onWeakChangeAndOperate(GameDirectoryManager.selectedInstanceProperty(), version -> {
                    if (modTab.isInitialized()) {
                        modTab.getNode().loadInstance(HMCLGameInstance.Optional.empty(repository));
                    }
                    if (modpackTab.isInitialized()) {
                        modpackTab.getNode().loadInstance(HMCLGameInstance.Optional.empty(repository));
                    }
                    if (resourcePackTab.isInitialized()) {
                        resourcePackTab.getNode().loadInstance(HMCLGameInstance.Optional.empty(repository));
                    }
                    if (shaderTab.isInitialized()) {
                        shaderTab.getNode().loadInstance(HMCLGameInstance.Optional.empty(repository));
                    }
                }));
            }
        });
    }

    @Override
    public ReadOnlyObjectProperty<State> stateProperty() {
        return state.getReadOnlyProperty();
    }

    public void showGameDownloads() {
        tabController.selectTab(newGameTab, false);
    }

    public void showModpackDownloads() {
        tabController.selectTab(modpackTab, false);
    }

    public DownloadListPage showResourcePackDownloads() {
        tabController.selectTab(resourcePackTab, false);
        return resourcePackTab.getNode();
    }

    public DownloadListPage showModDownloads() {
        tabController.selectTab(modTab, false);
        return modTab.getNode();
    }

}
