// SPDX-FileCopyrightText: Copyright (C) 2021 The HMCL Authors
// SPDX-License-Identifier: GPL-3.0-or-later WITH AdditionRef-HMCL
package org.jackhuang.hmcl.ui.main;

import com.jfoenix.controls.JFXPopup;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.geometry.Pos;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.jackhuang.hmcl.game.GameInstanceID;
import org.jackhuang.hmcl.game.HMCLGameInstance;
import org.jackhuang.hmcl.game.ModpackHelper;
import org.jackhuang.hmcl.setting.GameDirectoryManager;
import org.jackhuang.hmcl.ui.Controllers;
import org.jackhuang.hmcl.ui.FXUtils;
import org.jackhuang.hmcl.ui.SVG;
import org.jackhuang.hmcl.ui.animation.AnimationUtils;
import org.jackhuang.hmcl.ui.construct.AdvancedListItem;
import org.jackhuang.hmcl.ui.construct.MessageDialogPane;
import org.jackhuang.hmcl.ui.decorator.DecoratorPage;
import org.jackhuang.hmcl.ui.download.ModpackInstallWizardProvider;
import org.jackhuang.hmcl.ui.instances.GameAdvancedListItem;
import org.jackhuang.hmcl.ui.instances.GameListPopupMenu;
import org.jackhuang.hmcl.ui.instances.Instances;
import org.jackhuang.hmcl.ui.nbt.NBTEditorPage;
import org.jackhuang.hmcl.ui.nbt.NBTFileType;
import org.jackhuang.hmcl.upgrade.UpdateChecker;
import org.jackhuang.hmcl.util.Lang;
import org.jackhuang.hmcl.util.StringUtils;
import org.jackhuang.hmcl.util.io.FileUtils;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

import static org.jackhuang.hmcl.util.i18n.I18n.i18n;
import static org.jackhuang.hmcl.util.logging.Logger.LOG;

/// Displays the home content above the launcher navigation bar.
public class RootPage extends BorderPane implements DecoratorPage {
    /// The home content, created on first access.
    private @Nullable MainPage mainPage;

    /// Creates the home page and its navigation entries.
    public RootPage() {
        GameAdvancedListItem gameInstanceItem = new GameAdvancedListItem();
        gameInstanceItem.setOnAction(e -> {
            @Nullable HMCLGameInstance instance = GameDirectoryManager.getSelectedRepository().getSelectedInstance();
            if (instance == null) {
                Controllers.navigate(Controllers.getGameListPage());
            } else {
                Instances.modifyGameSettings(instance);
            }
        });
        FXUtils.onScroll(gameInstanceItem, getMainPage().getInstances(), list -> {
            @Nullable HMCLGameInstance currentGame = getMainPage().getCurrentGame();
            @Nullable GameInstanceID currentId = currentGame != null ? currentGame.getId() : null;
            return Lang.indexWhere(list, instance -> instance.getId().equals(currentId));
        }, instance -> instance.getRepository().setSelectedInstance(instance));
        FXUtils.onSecondaryButtonClicked(gameInstanceItem, () -> showGameListPopupMenu(gameInstanceItem));

        if (AnimationUtils.isAnimationEnabled()) {
            gameInstanceItem.setPrepareAction(Controllers::prepareGameInstancePage);
        }

        AdvancedListItem gameListItem = new AdvancedListItem();
        gameListItem.setLeftIcon(SVG.FORMAT_LIST_BULLETED);
        gameListItem.setTitle(i18n("instance.manage"));
        gameListItem.setOnAction(e -> Controllers.navigate(Controllers.getGameListPage()));
        FXUtils.onSecondaryButtonClicked(gameListItem, () -> showGameListPopupMenu(gameListItem));

        if (AnimationUtils.isAnimationEnabled()) {
            gameListItem.setPrepareAction(Controllers::prepareGameListPage);
        }

        AdvancedListItem downloadItem = new AdvancedListItem();
        downloadItem.setLeftIcon(SVG.DOWNLOAD);
        downloadItem.setTitle(i18n("download"));
        downloadItem.setOnAction(e -> Instances.addNewGame());

        if (AnimationUtils.isAnimationEnabled()) {
            downloadItem.setPrepareAction(Controllers::prepareDownloadPage);
        }

        AdvancedListItem launcherSettingsItem = new AdvancedListItem();
        launcherSettingsItem.setLeftIcon(SVG.SETTINGS);
        launcherSettingsItem.setTitle(i18n("settings"));
        launcherSettingsItem.setOnAction(e -> {
            Controllers.getSettingsPage().showGameSettings(GameDirectoryManager.getSelectedRepository());
            Controllers.navigate(Controllers.getSettingsPage());
        });

        if (AnimationUtils.isAnimationEnabled()) {
            launcherSettingsItem.setPrepareAction(Controllers::prepareSettingsPage);
        }

        HBox navigation = new HBox(8, gameInstanceItem, gameListItem, downloadItem, launcherSettingsItem);
        navigation.setAlignment(Pos.CENTER);
        navigation.getStyleClass().add("home-navigation");
        // Only the current-instance label has a user-defined length.
        gameInstanceItem.setMinWidth(142);
        gameInstanceItem.setMaxWidth(230);
        HBox.setHgrow(gameInstanceItem, Priority.ALWAYS);
        setBottom(navigation);
        setCenter(getMainPage());
    }

    /// Exposes the home page's window controls and title-bar content.
    @Override
    public ReadOnlyObjectProperty<State> stateProperty() {
        return getMainPage().stateProperty();
    }

    /// Returns the home content with repository bindings and file-drop handling installed.
    public MainPage getMainPage() {
        if (mainPage == null) {
            MainPage mainPage = new MainPage();
            FXUtils.applyDragListener(mainPage,
                    file -> ModpackHelper.isFileModpackByExtension(file) || NBTFileType.isNBTFileByExtension(file) || "json".equalsIgnoreCase(FileUtils.getExtension(file)),
                    modpacks -> {
                        Path file = modpacks.get(0);
                        if (ModpackHelper.isFileModpackByExtension(file)) {
                            Controllers.getDecorator().startWizard(
                                    new ModpackInstallWizardProvider(GameDirectoryManager.getSelectedRepository(), file),
                                    i18n("install.modpack"));
                        } else if (NBTFileType.isNBTFileByExtension(file)) {
                            try {
                                Controllers.navigate(new NBTEditorPage(file));
                            } catch (Throwable e) {
                                LOG.warning("Fail to open nbt file", e);
                                Controllers.dialog(i18n("nbt.open.failed") + "\n\n" + StringUtils.getStackTrace(e),
                                        i18n("message.error"), MessageDialogPane.MessageType.ERROR);
                            }
                        } else if ("json".equalsIgnoreCase(FileUtils.getExtension(file))) {
                            Instances.installFromJson(GameDirectoryManager.getSelectedRepository(), file);
                        }
                    });

            FXUtils.onChangeAndOperate(GameDirectoryManager.selectedInstanceProperty(), mainPage::setCurrentGame);
            mainPage.latestVersionProperty().bind(UpdateChecker.latestVersionProperty());
            this.mainPage = mainPage;
        }
        return mainPage;
    }

    /// Opens the instance selection menu above the bottom navigation entry.
    private void showGameListPopupMenu(Region gameListItem) {
        GameListPopupMenu.show(gameListItem,
                JFXPopup.PopupVPosition.BOTTOM,
                JFXPopup.PopupHPosition.LEFT,
                0,
                -gameListItem.getHeight() - 4,
                getMainPage().getInstances());
    }
}
