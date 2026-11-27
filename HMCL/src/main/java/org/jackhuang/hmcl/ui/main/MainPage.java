// SPDX-FileCopyrightText: Copyright (C) 2021 The HMCL Authors
// SPDX-License-Identifier: GPL-3.0-or-later WITH AdditionRef-HMCL
package org.jackhuang.hmcl.ui.main;

import com.jfoenix.controls.JFXButton;
import com.jfoenix.controls.JFXPopup;
import com.jfoenix.utils.JFXNodeUtils;
import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.RotateTransition;
import javafx.animation.Timeline;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
import javafx.beans.property.*;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.effect.BlurType;
import javafx.scene.effect.DropShadow;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.jackhuang.hmcl.game.*;
import org.jackhuang.hmcl.setting.GameDirectoryManager;
import org.jackhuang.hmcl.ui.Controllers;
import org.jackhuang.hmcl.ui.FXUtils;
import org.jackhuang.hmcl.ui.SVG;
import org.jackhuang.hmcl.ui.animation.AnimationUtils;
import org.jackhuang.hmcl.ui.construct.MessageDialogPane;
import org.jackhuang.hmcl.ui.construct.RipplerContainer;
import org.jackhuang.hmcl.ui.construct.TwoLineListItem;
import org.jackhuang.hmcl.ui.decorator.DecoratorPage;
import org.jackhuang.hmcl.ui.download.PresetGameInstaller;
import org.jackhuang.hmcl.ui.instances.GameListPopupMenu;
import org.jackhuang.hmcl.ui.instances.Instances;
import org.jackhuang.hmcl.upgrade.RemoteVersion;
import org.jackhuang.hmcl.upgrade.UpdateChecker;
import org.jackhuang.hmcl.upgrade.UpdateHandler;
import org.jackhuang.hmcl.util.Lang;
import org.jackhuang.hmcl.util.i18n.I18n;
import org.jackhuang.hmcl.util.javafx.BindingMapping;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;

import java.util.Objects;
import java.util.function.Consumer;

import static org.jackhuang.hmcl.setting.SettingsManager.state;
import static org.jackhuang.hmcl.ui.FXUtils.SINE;
import static org.jackhuang.hmcl.util.i18n.I18n.i18n;

/// Displays the launcher home controls for the currently selected game repository.
public final class MainPage extends StackPane implements DecoratorPage {
    private final ReadOnlyObjectWrapper<State> state = new ReadOnlyObjectWrapper<>();

    private final ObjectProperty<@Nullable HMCLGameInstance> currentGame = new SimpleObjectProperty<>(this, "currentGame");
    private final BooleanProperty showUpdate = new SimpleBooleanProperty(this, "showUpdate");
    private final BooleanProperty showUpdateDialog = new SimpleBooleanProperty(this, "showUpdateDialog");
    private final ObjectProperty<RemoteVersion> latestVersion = new SimpleObjectProperty<>(this, "latestVersion");
    /// Mutable storage for visible instances from the selected repository's current snapshot.
    private final ObservableList<HMCLGameInstance> mutableInstances = FXCollections.observableArrayList();

    /// Read-only observable view of [#mutableInstances].
    private final @UnmodifiableView ObservableList<HMCLGameInstance> instances =
            FXCollections.unmodifiableObservableList(mutableInstances);

    /// Current snapshot of the repository selected by [GameDirectoryManager].
    private final ObservableValue<HMCLGameRepositorySnapshot> selectedRepositorySnapshot =
            BindingMapping.of(GameDirectoryManager.selectedRepositoryProperty())
                    .flatMap(HMCLGameRepository::snapshotProperty);

    private final StackPane updatePane;
    private final JFXButton menuButton;

    private RemoteVersion lastShownVersion;

    {
        HBox titleNode = new HBox(8);
        titleNode.setPadding(new Insets(0, 0, 0, 2));
        titleNode.setAlignment(Pos.CENTER_LEFT);

        ImageView titleIcon = new ImageView(FXUtils.newBuiltinImage("/assets/img/icon-title.png"));
        if (I18n.isUpsideDown()) {
            titleIcon.setRotate(180);
        }
        titleNode.getChildren().setAll(titleIcon);

        state.setValue(new State(null, titleNode, false, false, true));

        setPadding(new Insets(20));

        updatePane = new StackPane();
        updatePane.setVisible(false);
        updatePane.getStyleClass().add("bubble");
        FXUtils.setLimitWidth(updatePane, 230);
        FXUtils.setLimitHeight(updatePane, 55);
        StackPane.setAlignment(updatePane, Pos.TOP_RIGHT);
        FXUtils.onClicked(updatePane, this::onUpgrade);
        updatePane.setCursor(Cursor.HAND);
        FXUtils.onChange(showUpdateProperty(), this::doAnimation);
        FXUtils.onChange(showUpdateDialogProperty(), this::showUpdateDialog);

        {
            HBox hBox = new HBox();
            hBox.setSpacing(12);
            hBox.setAlignment(Pos.CENTER_LEFT);
            StackPane.setAlignment(hBox, Pos.CENTER_LEFT);
            StackPane.setMargin(hBox, new Insets(9, 12, 9, 16));
            {
                TwoLineListItem prompt = new TwoLineListItem();
                prompt.setSubtitle(i18n("update.bubble.subtitle"));
                prompt.setPickOnBounds(false);
                prompt.titleProperty().bind(BindingMapping.of(latestVersionProperty()).map(latestVersion ->
                        latestVersion == null ? "" : i18n("update.bubble.title", latestVersion.version())));

                hBox.getChildren().setAll(SVG.UPDATE.createIcon(20), prompt);
            }

            JFXButton closeUpdateButton = new JFXButton();
            closeUpdateButton.setGraphic(SVG.CLOSE.createIcon(10));
            StackPane.setAlignment(closeUpdateButton, Pos.TOP_RIGHT);
            closeUpdateButton.getStyleClass().add("toggle-icon-tiny");
            StackPane.setMargin(closeUpdateButton, new Insets(5));
            closeUpdateButton.setOnAction(e -> closeUpdateBubble());

            updatePane.getChildren().setAll(new RipplerContainer(hBox), closeUpdateButton);
        }

        HBox launchPane = new HBox();
        launchPane.getStyleClass().add("launch-pane");
        FXUtils.onChangeAndOperate(selectedRepositorySnapshot, ignored -> mutableInstances.setAll(GameDirectoryManager.getSelectedRepository().getDisplayInstances().toList()));
        FXUtils.onScroll(launchPane, instances, list -> {
            @Nullable HMCLGameInstance currentGame = getCurrentGame();
            @Nullable GameInstanceID currentId = currentGame != null ? currentGame.getId() : null;
            return Lang.indexWhere(list, instance -> instance.getId().equals(currentId));
        }, instance -> instance.getRepository().setSelectedInstance(instance));

        {
            JFXButton launchButton = new JFXButton();
            launchButton.getStyleClass().add("launch-button");
            launchButton.setDefaultButton(true);
            {
                VBox graphic = new VBox();
                graphic.setAlignment(Pos.CENTER);
                Label launchLabel = new Label();
                launchLabel.setStyle("-fx-font-size: 16px;");
                Label currentLabel = new Label();
                currentLabel.setStyle("-fx-font-size: 12px;");

                FXUtils.onChangeAndOperate(currentGameProperty(), new Consumer<>() {
                    private Tooltip tooltip;

                    @Override
                    public void accept(@Nullable HMCLGameInstance currentGame) {
                        if (currentGame == null) {
                            launchLabel.setText(i18n("instance.launch.empty"));
                            currentLabel.setText(null);
                            graphic.getChildren().setAll(launchLabel);
                            FXUtils.setOnActionWithCooldown(launchButton, MainPage.this::launchNoGame);
                            if (tooltip == null)
                                tooltip = new Tooltip(i18n("islands.install_and_launch.tooltip", PresetGameInstaller.GAME_VERSION));
                            FXUtils.installFastTooltip(launchButton, tooltip);
                        } else {
                            launchLabel.setText(i18n("instance.launch"));
                            currentLabel.setText(currentGame.getId().toString());
                            graphic.getChildren().setAll(launchLabel, currentLabel);
                            FXUtils.setOnActionWithCooldown(launchButton, MainPage.this::launch);
                            if (tooltip != null)
                                Tooltip.uninstall(launchButton, tooltip);
                        }
                    }
                });

                launchButton.setGraphic(graphic);
            }

            menuButton = new JFXButton();
            menuButton.getStyleClass().add("menu-button");
            menuButton.setOnAction(e -> {
                if (GameListPopupMenu.hideShowing(menuButton)) {
                    return;
                }

                JFXPopup popup = GameListPopupMenu.showAndGetPopup(
                        menuButton,
                        JFXPopup.PopupVPosition.BOTTOM,
                        JFXPopup.PopupHPosition.RIGHT,
                        0,
                        -menuButton.getHeight(),
                        instances
                );

                Node graphic = menuButton.getGraphic();
                if (graphic != null) {
                    if (AnimationUtils.isAnimationEnabled()) {
                        Duration duration = Duration.millis(200);
                        RotateTransition rotateOpen = new RotateTransition(duration, graphic);
                        rotateOpen.setToAngle(-180);
                        FXUtils.playAnimation(graphic, "arrow-rotation", rotateOpen);

                        popup.setOnHidden(windowEvent -> {
                            RotateTransition rotateClose = new RotateTransition(duration, graphic);
                            rotateClose.setToAngle(0);
                            FXUtils.playAnimation(graphic, "arrow-rotation", rotateClose);
                        });
                    } else {
                        graphic.setRotate(-180);
                        popup.setOnHidden(windowEvent -> graphic.setRotate(0));
                    }
                }
            });
            FXUtils.installFastTooltip(menuButton, i18n("instance.switch"));
            menuButton.setGraphic(SVG.ARROW_DROP_UP.createIcon(30));

            EventHandler<MouseEvent> secondaryClickHandle = event -> {
                if (event.getButton() == MouseButton.SECONDARY && event.getClickCount() == 1) {
                    menuButton.fire();
                    event.consume();
                }
            };
            launchButton.addEventHandler(MouseEvent.MOUSE_CLICKED, secondaryClickHandle);
            menuButton.addEventHandler(MouseEvent.MOUSE_CLICKED, secondaryClickHandle);

            launchPane.getChildren().setAll(launchButton, menuButton);
        }

        VBox launchColumn = createLaunchColumn(new PlayerSkinCard(), launchPane, menuButton);
        StackPane.setAlignment(launchColumn, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(launchColumn, new Insets(60, 0, 0, 0));
        StackPane wordmark = createWordmark();
        StackPane.setMargin(wordmark, new Insets(0, 250, 0, 0));
        getChildren().addAll(wordmark, launchColumn, updatePane);
    }

    /// Creates the horizontal brand label and pauses its glow when the home page is detached.
    private static StackPane createWordmark() {
        Label label = new Label("Islands");
        label.getStyleClass().add("home-wordmark");
        DropShadow glow = new DropShadow(BlurType.GAUSSIAN, Color.web("#63CDE7"), 18, 0.12, 0, 0);
        label.setEffect(glow);

        if (AnimationUtils.isAnimationEnabled()) {
            Timeline breathing = new Timeline(
                    new KeyFrame(Duration.ZERO,
                            new KeyValue(glow.radiusProperty(), 18),
                            new KeyValue(glow.spreadProperty(), 0.12)),
                    new KeyFrame(Duration.seconds(2.8),
                            new KeyValue(glow.radiusProperty(), 42, Interpolator.EASE_BOTH),
                            new KeyValue(glow.spreadProperty(), 0.32, Interpolator.EASE_BOTH)));
            breathing.setAutoReverse(true);
            breathing.setCycleCount(Animation.INDEFINITE);
            Runnable update = () -> {
                if (label.getScene() != null && JFXNodeUtils.isTreeVisible(label)) {
                    breathing.play();
                } else {
                    breathing.pause();
                }
            };
            label.sceneProperty().addListener(ignored -> update.run());
            JFXNodeUtils.treeVisibleProperty(label).addListener(ignored -> update.run());
        }

        StackPane area = new StackPane(label);
        area.setMouseTransparent(true);
        return area;
    }

    /// Aligns and scales the appearance controls above the primary launch button.
    static VBox createLaunchColumn(Region skinCard, HBox launchPane, Region instanceSwitcher) {
        StackPane skinArea = new StackPane(new Group(skinCard));
        skinArea.setAlignment(Pos.BOTTOM_CENTER);
        skinArea.setMinSize(0, 0);
        skinArea.setPrefSize(0, 0);
        // Keep the preview centered over the launch button, excluding the instance switcher.
        skinArea.paddingProperty().bind(Bindings.createObjectBinding(
                () -> new Insets(0, instanceSwitcher.getWidth(), 0, 0), instanceSwitcher.widthProperty()));
        VBox.setVgrow(skinArea, Priority.ALWAYS);

        // One transform keeps the model and all three controls proportional.
        DoubleBinding skinScale = Bindings.createDoubleBinding(() -> {
            var bounds = skinCard.getLayoutBounds();
            if (bounds.getWidth() == 0 || bounds.getHeight() == 0) {
                return 1.0;
            }
            double availableWidth = skinArea.getWidth() - skinArea.getInsets().getRight();
            return Math.max(0, Math.min(availableWidth / bounds.getWidth(),
                    skinArea.getHeight() / bounds.getHeight()));
        }, skinArea.widthProperty(), skinArea.heightProperty(), skinArea.insetsProperty(), skinCard.layoutBoundsProperty());
        skinCard.scaleXProperty().bind(skinScale);
        skinCard.scaleYProperty().bind(skinScale);

        VBox launchColumn = new VBox(8, skinArea, launchPane);
        launchColumn.setAlignment(Pos.BOTTOM_RIGHT);
        launchColumn.setMaxWidth(USE_PREF_SIZE);
        launchColumn.setPickOnBounds(false);
        return launchColumn;
    }

    private void showUpdateDialog(boolean show) {
        if (show && getLatestVersion() != null && !Objects.equals(getLatestVersion(), lastShownVersion)
                && !Objects.equals(state().getPromptedVersion(), getLatestVersion().version())
        ) {
            lastShownVersion = getLatestVersion();
            Controllers.dialogLater(new MessageDialogPane.Builder("", i18n("update.bubble.title", getLatestVersion().version()), MessageDialogPane.MessageType.INFO)
                    .addAction(i18n("button.view"), () -> {
                        state().setPromptedVersion(getLatestVersion().version());
                        onUpgrade();
                    })
                    .addCancel(null)
                    .build());
        }
    }

    private void doAnimation(boolean show) {
        if (AnimationUtils.isAnimationEnabled()) {
            Duration duration = Duration.millis(320);
            Timeline nowAnimation = new Timeline();
            nowAnimation.getKeyFrames().addAll(
                    new KeyFrame(Duration.ZERO,
                            new KeyValue(updatePane.translateXProperty(), show ? 260 : 0, SINE)),
                    new KeyFrame(duration,
                            new KeyValue(updatePane.translateXProperty(), show ? 0 : 260, SINE)));
            if (show) nowAnimation.getKeyFrames().add(
                    new KeyFrame(Duration.ZERO, e -> updatePane.setVisible(true)));
            else nowAnimation.getKeyFrames().add(
                    new KeyFrame(duration, e -> updatePane.setVisible(false)));
            nowAnimation.play();
        } else {
            updatePane.setVisible(show);
        }
    }

    private void launch() {
        HMCLGameRepository repository = GameDirectoryManager.getSelectedRepository();
        Instances.launch(repository.getSelectedInstance());
    }

    /// Installs the recommended official pack and launches the resulting instance.
    private void launchNoGame() {
        PresetGameInstaller.install(PresetGameInstaller.Preset.OFFICIAL, true);
    }

    private void onUpgrade() {
        RemoteVersion target = UpdateChecker.getLatestVersion();
        if (target == null) {
            return;
        }
        UpdateHandler.updateFrom(target);
    }

    private void closeUpdateBubble() {
        showUpdate.unbind();
        showUpdate.set(false);
    }

    @Override
    public ReadOnlyObjectWrapper<State> stateProperty() {
        return state;
    }

    /// Returns the instance shown by the launch controls.
    ///
    /// @return the current instance, or `null` when no instance is selected
    public @Nullable HMCLGameInstance getCurrentGame() {
        return currentGame.get();
    }

    /// Returns the property for the instance shown by the launch controls.
    ///
    /// @return the current-instance property
    public ObjectProperty<@Nullable HMCLGameInstance> currentGameProperty() {
        return currentGame;
    }

    /// Sets the instance shown by the launch controls.
    ///
    /// @param currentGame the instance to show, or `null` to show the empty state
    public void setCurrentGame(@Nullable HMCLGameInstance currentGame) {
        this.currentGame.set(currentGame);
    }

    /// Returns the observable instances displayed by launch-selection controls.
    ///
    /// The list is updated from the selected repository's published snapshot and contains no hidden
    /// instances. The returned view cannot be mutated.
    ///
    /// @return the observable launch-menu instances
    public @UnmodifiableView ObservableList<HMCLGameInstance> getInstances() {
        return instances;
    }

    public boolean isShowUpdate() {
        return showUpdate.get();
    }

    public BooleanProperty showUpdateProperty() {
        return showUpdate;
    }

    public void setShowUpdate(boolean showUpdate) {
        this.showUpdate.set(showUpdate);
    }

    public boolean isShowUpdateDialog() {
        return showUpdateDialog.get();
    }

    public BooleanProperty showUpdateDialogProperty() {
        return showUpdateDialog;
    }

    public void setShowUpdateDialog(boolean showUpdateDialog) {
        this.showUpdateDialog.set(showUpdateDialog);
    }

    public RemoteVersion getLatestVersion() {
        return latestVersion.get();
    }

    public ObjectProperty<RemoteVersion> latestVersionProperty() {
        return latestVersion;
    }

    public void setLatestVersion(RemoteVersion latestVersion) {
        this.latestVersion.set(latestVersion);
    }

}
