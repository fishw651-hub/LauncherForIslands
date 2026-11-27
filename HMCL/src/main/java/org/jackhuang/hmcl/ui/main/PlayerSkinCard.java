// SPDX-FileCopyrightText: Copyright (C) 2026 The HMCL Authors
// SPDX-License-Identifier: GPL-3.0-or-later WITH AdditionRef-HMCL
package org.jackhuang.hmcl.ui.main;

import com.jfoenix.controls.JFXButton;
import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import org.jackhuang.hmcl.auth.Account;
import org.jackhuang.hmcl.auth.microsoft.MicrosoftAccount;
import org.jackhuang.hmcl.auth.microsoft.MicrosoftService;
import org.jackhuang.hmcl.auth.offline.OfflineAccount;
import org.jackhuang.hmcl.auth.offline.Skin;
import org.jackhuang.hmcl.auth.yggdrasil.Texture;
import org.jackhuang.hmcl.auth.yggdrasil.TextureModel;
import org.jackhuang.hmcl.auth.yggdrasil.TextureType;
import org.jackhuang.hmcl.game.TexturesLoader;
import org.jackhuang.hmcl.setting.Accounts;
import org.jackhuang.hmcl.task.Schedulers;
import org.jackhuang.hmcl.task.Task;
import org.jackhuang.hmcl.ui.Controllers;
import org.jackhuang.hmcl.ui.FXUtils;
import org.jackhuang.hmcl.ui.SVG;
import org.jackhuang.hmcl.ui.WeakListenerHolder;
import org.jackhuang.hmcl.ui.account.AccountListItem;
import org.jackhuang.hmcl.ui.construct.MessageDialogPane;
import org.jackhuang.hmcl.ui.skin.SkinCanvas;
import org.jackhuang.hmcl.util.TaskCancellationAction;
import org.jackhuang.hmcl.util.skin.NormalizedSkin;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;

import static org.jackhuang.hmcl.util.i18n.I18n.i18n;
import static org.jackhuang.hmcl.util.logging.Logger.LOG;

/// Shows the selected player's appearance and provides quick skin and cape actions.
@NotNullByDefault
final class PlayerSkinCard extends VBox {
    /// Preview width in logical pixels.
    private static final int PREVIEW_WIDTH = 208;
    /// Preview height in logical pixels.
    private static final int PREVIEW_HEIGHT = 224;

    /// Keeps the selected-account observer alive for the life of this card.
    private final WeakListenerHolder listeners = new WeakListenerHolder();
    /// The 3D model, when the JavaFX pipeline supports it.
    private final @Nullable SkinCanvas model;
    /// Avatar drawn when the platform lacks JavaFX 3D support.
    private final Canvas avatar = new Canvas(96, 96);
    /// The most recent unscaled image shown by the renderer.
    private Image currentSkin = TexturesLoader.getDefaultSkinImage();
    /// State of the account observer, replaced on account changes.
    private WeakListenerHolder accountListeners = new WeakListenerHolder();
    /// Identifies the newest preview request so an older load cannot replace it.
    private int previewRequest;

    /// Creates and connects the preview and toolbar to the selected account.
    PlayerSkinCard() {
        setSpacing(4);
        setPadding(new Insets(8));
        setAlignment(Pos.CENTER);
        setPickOnBounds(false);

        StackPane preview = new StackPane();
        FXUtils.setLimitWidth(preview, PREVIEW_WIDTH);
        FXUtils.setLimitHeight(preview, PREVIEW_HEIGHT);
        if (Platform.isSupported(ConditionalFeature.SCENE3D)) {
            SkinCanvas canvas = new SkinCanvas(currentSkin, PREVIEW_WIDTH, PREVIEW_HEIGHT, true);
            canvas.makeBackgroundTransparent();
            canvas.enableHorizontalRotation(0.75);
            canvas.setCursor(Cursor.OPEN_HAND);
            preview.getChildren().add(canvas);
            model = canvas;
            Timeline walk = createWalk(canvas);
            sceneProperty().addListener((observable, previous, scene) -> {
                if (scene == null) {
                    walk.stop();
                } else {
                    walk.play();
                }
            });
        } else {
            model = null;
            preview.getChildren().add(avatar);
        }

        JFXButton menu = button(SVG.MENU, i18n("islands.appearance.menu"));
        menu.setOnAction(event -> showAppearanceMenu(menu));
        menu.disableProperty().bind(Accounts.selectedAccountProperty().isNull());
        JFXButton edit = button(SVG.EDIT, i18n("account.skin.edit"));
        edit.setOnAction(event -> showEditMenu(edit));
        JFXButton accounts = button(SVG.PERSON, i18n("account.manage"));
        accounts.setOnAction(event -> Controllers.navigate(Controllers.getAccountListPage()));
        HBox toolbar = new HBox(12, menu, edit, accounts);
        toolbar.setAlignment(Pos.CENTER);
        getChildren().setAll(preview, toolbar);

        listeners.onWeakChangeAndOperate(Accounts.selectedAccountProperty(), this::observeAccount);
    }

    /// Creates an icon button with its action name available to tooltips and assistive technology.
    private static JFXButton button(SVG icon, String name) {
        JFXButton button = FXUtils.newToggleButton4(icon, 18);
        button.setAccessibleText(name);
        FXUtils.installFastTooltip(button, name);
        return button;
    }

    /// Animates alternating arm and leg swings while the preview is attached.
    private static Timeline createWalk(SkinCanvas canvas) {
        Timeline walk = new Timeline(
                new KeyFrame(Duration.ZERO, stride(canvas, -26)),
                new KeyFrame(Duration.millis(450), stride(canvas, 26)),
                new KeyFrame(Duration.millis(900), stride(canvas, -26)));
        walk.setCycleCount(Animation.INDEFINITE);
        return walk;
    }

    /// Targets the four limbs for a single pose in the walk cycle.
    private static KeyValue @org.jetbrains.annotations.Unmodifiable [] stride(SkinCanvas canvas, double angle) {
        return new KeyValue[]{
                new KeyValue(canvas.larm.getXRotate().angleProperty(), angle, Interpolator.EASE_BOTH),
                new KeyValue(canvas.rarm.getXRotate().angleProperty(), -angle, Interpolator.EASE_BOTH),
                new KeyValue(canvas.lleg.getXRotate().angleProperty(), -angle, Interpolator.EASE_BOTH),
                new KeyValue(canvas.rleg.getXRotate().angleProperty(), angle, Interpolator.EASE_BOTH)
        };
    }

    /// Watches the active source and falls back to a built-in skin while textures load.
    private void observeAccount(@Nullable Account account) {
        accountListeners = new WeakListenerHolder();
        ++previewRequest;
        if (account == null) {
            render(TexturesLoader.getDefaultSkinImage(), false, null);
            return;
        }
        TexturesLoader.LoadedTexture fallback = TexturesLoader.getDefaultSkin(account.getProfileID());
        render(fallback.image(), isSlim(fallback), null);
        if (account instanceof OfflineAccount offline) {
            accountListeners.add(FXUtils.observeWeak(() -> loadOffline(offline, fallback), offline));
        } else {
            ObservableValue<Optional<Map<TextureType, Texture>>> textures = account.getTextures();
            accountListeners.onWeakChangeAndOperate(textures, available -> {
                if (Accounts.getSelectedAccount() == account) {
                    loadOnline(available, fallback);
                }
            });
            // The account can return a new binding on each call. Keep this one connected.
            accountListeners.add(textures);
        }
    }

    /// Loads local or skin-provider textures for an offline account.
    private void loadOffline(OfflineAccount account, TexturesLoader.LoadedTexture fallback) {
        if (Accounts.getSelectedAccount() != account) {
            return;
        }
        int request = ++previewRequest;
        @Nullable Skin skin = account.getSkin();
        if (skin == null) {
            render(fallback.image(), isSlim(fallback), null);
            return;
        }
        skin.load(account.getProfileName()).whenComplete(Schedulers.javafx(),
                (@Nullable Skin.LoadedSkin loaded, @Nullable Exception failure) -> {
                    if (request != previewRequest) {
                        return;
                    }
                    if (failure != null) {
                        LOG.warning("Failed to load the offline player appearance", failure);
                    }
                    @Nullable org.jackhuang.hmcl.auth.offline.Texture body = loaded == null ? null : loaded.skin();
                    @Nullable org.jackhuang.hmcl.auth.offline.Texture cape = loaded == null ? null : loaded.cape();
                    render(body == null ? fallback.image() : body.image(),
                            body == null ? isSlim(fallback) : loaded.model() == TextureModel.SLIM,
                            cape == null ? null : cape.image());
                }).start();
    }

    /// Loads the current skin and equipped cape without blocking the JavaFX application thread.
    private void loadOnline(Optional<Map<TextureType, Texture>> available, TexturesLoader.LoadedTexture fallback) {
        int request = ++previewRequest;
        @Nullable Texture skin = available.map(map -> map.get(TextureType.SKIN)).orElse(null);
        @Nullable Texture cape = available.map(map -> map.get(TextureType.CAPE)).orElse(null);
        Task.supplyAsync(Schedulers.io(), () -> {
            TexturesLoader.LoadedTexture body = Objects.requireNonNullElse(loadTexture(skin), fallback);
            @Nullable TexturesLoader.LoadedTexture back = loadTexture(cape);
            return new Appearance(body.image(), isSlim(body), back == null ? null : back.image());
        }).whenComplete(Schedulers.javafx(), (@Nullable Appearance result, @Nullable Exception failure) -> {
            if (request == previewRequest && result != null) {
                render(result.skin(), result.slim(), result.cape());
            }
        }).start();
    }

    /// Uses the standard texture cache and returns null when fetching fails.
    private static @Nullable TexturesLoader.LoadedTexture loadTexture(@Nullable Texture texture) {
        if (texture != null) {
            try {
                return TexturesLoader.loadTexture(texture);
            } catch (Throwable failure) {
                LOG.warning("Failed to load player texture", failure);
            }
        }
        return null;
    }

    /// Reads the arm model from cached texture metadata.
    private static boolean isSlim(TexturesLoader.LoadedTexture skin) {
        return TextureModel.SLIM.modelName.equals(skin.metadata().get("model"));
    }

    /// Applies a texture set without changing the user's camera angle.
    private void render(Image skin, boolean slim, @Nullable Image cape) {
        currentSkin = skin;
        if (model != null) {
            model.updateSkin(skin, slim, cape);
        } else {
            TexturesLoader.drawAvatar(avatar, skin);
        }
    }

    /// Opens the quick skin presets and the selected account's available cape controls.
    private void showAppearanceMenu(Node owner) {
        @Nullable Account account = Accounts.selectedAccountProperty().get();
        if (account == null) {
            return;
        }
        if (account instanceof OfflineAccount offline) {
            ContextMenu menu = new ContextMenu(
                    item(i18n("islands.appearance.default_skin"), () -> setOfflinePreset(offline, Skin.Type.DEFAULT, TextureModel.WIDE)),
                    item("Steve", () -> setOfflinePreset(offline, Skin.Type.STEVE, TextureModel.WIDE)),
                    item("Alex", () -> setOfflinePreset(offline, Skin.Type.ALEX, TextureModel.SLIM)),
                    new SeparatorMenuItem(),
                    item(i18n("islands.appearance.choose_cape"), () -> chooseLocalTexture(offline, true)),
                    item(i18n("islands.appearance.remove_local_cape"), () -> setLocalCape(offline, null)));
            menu.show(owner, Side.TOP, 0, -4);
        } else {
            AccountListItem accountItem = new AccountListItem(account);
            ContextMenu menu = new ContextMenu();
            if (accountItem.canUploadSkin().get()) {
                menu.getItems().addAll(
                        item("Steve", () -> uploadPreset(accountItem, "wide/steve", false)),
                        item("Alex", () -> uploadPreset(accountItem, "slim/alex", true)));
            }
            if (account instanceof MicrosoftAccount microsoft) {
                Menu capes = new Menu(i18n("account.cape"));
                capes.setOnShowing(event -> loadCapes(microsoft, capes));
                capes.getItems().add(item(i18n("islands.appearance.loading"), () -> {}));
                menu.getItems().add(capes);
            }
            if (menu.getItems().isEmpty()) {
                MenuItem unavailable = new MenuItem(i18n("islands.appearance.unavailable"));
                unavailable.setDisable(true);
                menu.getItems().add(unavailable);
            }
            menu.show(owner, Side.TOP, 0, -4);
        }
    }

    /// Loads a Microsoft account's owned capes when its submenu opens.
    private void loadCapes(MicrosoftAccount account, Menu menu) {
        MenuItem loading = new MenuItem(i18n("islands.appearance.loading"));
        loading.setDisable(true);
        menu.getItems().setAll(loading);
        Task.supplyAsync(Schedulers.io(), account::getCapes)
                .whenComplete(Schedulers.javafx(), (capes, failure) -> {
                    if (Accounts.selectedAccountProperty().get() != account || !menu.isShowing()) {
                        return;
                    }
                    if (failure != null || capes == null) {
                        MenuItem error = new MenuItem(i18n("message.failed"));
                        error.setDisable(true);
                        menu.getItems().setAll(error);
                        return;
                    }
                    menu.getItems().setAll(item(i18n("islands.appearance.no_cape"),
                            () -> changeCape(account, null)));
                    for (MicrosoftService.MinecraftProfileResponseCape cape : capes) {
                        MenuItem option = item(Objects.requireNonNullElse(cape.alias(), cape.id()), () -> changeCape(account, cape.id()));
                        option.setDisable("ACTIVE".equals(cape.state()));
                        menu.getItems().add(option);
                    }
                }).start();
    }

    /// Equips the selected cape through Minecraft Services.
    private void changeCape(MicrosoftAccount account, @Nullable String capeId) {
        runAppearanceTask(Task.runAsync(Schedulers.io(), () -> account.setActiveCape(capeId)), i18n("account.cape"));
    }

    /// Opens the actions for uploading a skin and saving the displayed texture.
    private void showEditMenu(Node owner) {
        @Nullable Account account = Accounts.selectedAccountProperty().get();
        MenuItem upload = item(i18n("account.skin.upload"), () -> {
            if (account instanceof OfflineAccount offline) {
                chooseLocalTexture(offline, false);
            } else if (account != null) {
                @Nullable Task<?> task = new AccountListItem(account).uploadSkin();
                if (task != null) {
                    Controllers.taskDialog(task, i18n("account.skin.upload"), TaskCancellationAction.NORMAL);
                }
            }
        });
        upload.setDisable(account == null || !new AccountListItem(account).canUploadSkin().get());
        new ContextMenu(upload, item(i18n("islands.appearance.save_skin"), this::saveSkin))
                .show(owner, Side.TOP, 0, -4);
    }

    /// Returns a menu entry whose action is invoked by click or keyboard.
    private static MenuItem item(String label, Runnable action) {
        MenuItem item = new MenuItem(label);
        item.setOnAction(event -> action.run());
        return item;
    }

    /// Selects a built-in skin while retaining any locally selected cape.
    private static void setOfflinePreset(OfflineAccount account, Skin.Type type, TextureModel model) {
        @Nullable Skin previous = account.getSkin();
        account.setSkin(new Skin(type, null, model, null, previous == null ? null : previous.localCapePath()));
    }

    /// Sets or removes the cape override while preserving the offline skin source.
    private static void setLocalCape(OfflineAccount account, @Nullable String path) {
        @Nullable Skin current = account.getSkin();
        if (current == null) {
            account.setSkin(new Skin(Skin.Type.DEFAULT, null, null, null, path));
        } else {
            account.setSkin(new Skin(current.type(), current.cslApi(), current.textureModel(),
                    current.localSkinPath(), path));
        }
    }

    /// Validates and applies the chosen PNG file to an offline account.
    private void chooseLocalTexture(OfflineAccount account, boolean cape) {
        FileChooser chooser = pngChooser(i18n(cape ? "islands.appearance.choose_cape" : "account.skin.upload"));
        @Nullable Path file = Controllers.showOpenDialog(chooser);
        if (file == null) {
            return;
        }
        runAppearanceTask(Task.supplyAsync(Schedulers.io(), () -> {
            try (var input = Files.newInputStream(file)) {
                Image image = new Image(input);
                if (cape) {
                    if (image.isError() || image.getWidth() < 64 || image.getWidth() != 2 * image.getHeight()) {
                        throw new IOException(i18n("islands.appearance.invalid_cape"));
                    }
                    return TextureModel.WIDE;
                }
                return new NormalizedSkin(image).isSlim() ? TextureModel.SLIM : TextureModel.WIDE;
            }
        }).thenAcceptAsync(Schedulers.javafx(), armModel -> {
            if (cape) {
                setLocalCape(account, file.toString());
            } else {
                @Nullable Skin previous = account.getSkin();
                account.setSkin(new Skin(Skin.Type.LOCAL_FILE, null, armModel, file.toString(),
                        previous == null ? null : previous.localCapePath()));
            }
        }), chooser.getTitle());
    }

    /// Uploads a bundled skin to an online account through its normal upload API.
    private void uploadPreset(AccountListItem accountItem, String resource, boolean slim) {
        Account account = accountItem.getAccount();
        Task<?> task = accountItem.refreshAsync().thenRunAsync(Schedulers.io(), () -> {
            Path file = Files.createTempFile("islands-skin-", ".png");
            try (var input = Objects.requireNonNull(
                    PlayerSkinCard.class.getResourceAsStream("/assets/img/skin/" + resource + ".png"))) {
                Files.copy(input, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                account.uploadSkin(slim, file);
            } finally {
                Files.deleteIfExists(file);
            }
        }).thenComposeAsync(accountItem.refreshAsync());
        runAppearanceTask(task, i18n("account.skin.upload"));
    }

    /// Saves the original skin atlas as a PNG, including transparent pixels.
    private void saveSkin() {
        FileChooser chooser = pngChooser(i18n("islands.appearance.save_skin"));
        chooser.setInitialFileName("skin.png");
        @Nullable Path file = Controllers.showSaveDialog(chooser);
        if (file == null) {
            return;
        }
        Image skin = currentSkin;
        runAppearanceTask(Task.runAsync(Schedulers.io(), () -> {
            int width = (int) skin.getWidth();
            int height = (int) skin.getHeight();
            PixelReader pixels = Objects.requireNonNull(skin.getPixelReader());
            BufferedImage output = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    output.setRGB(x, y, pixels.getArgb(x, y));
                }
            }
            if (!ImageIO.write(output, "png", file.toFile())) {
                throw new IOException("PNG encoder is unavailable");
            }
        }), chooser.getTitle());
    }

    /// Creates a file chooser filtered to Minecraft's PNG texture format.
    private static FileChooser pngChooser(String title) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG", "*.png"));
        return chooser;
    }

    /// Displays progress and reports a failed texture action.
    private static void runAppearanceTask(Task<?> task, String title) {
        Controllers.taskDialog(task.whenComplete(Schedulers.javafx(), (@Nullable Exception failure) -> {
            if (failure != null && !(failure instanceof CancellationException)) {
                Controllers.dialog(Accounts.localizeErrorMessage(failure), title, MessageDialogPane.MessageType.ERROR);
            }
        }), title, TaskCancellationAction.NORMAL);
    }

    /// A resolved preview consisting of the original skin atlas and an optional cape.
    @NotNullByDefault
    private record Appearance(Image skin, boolean slim, @Nullable Image cape) {
    }
}
