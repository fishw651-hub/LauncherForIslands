// SPDX-FileCopyrightText: Copyright (C) 2026 The HMCL Authors
// SPDX-License-Identifier: GPL-3.0-or-later WITH AdditionRef-HMCL
package org.jackhuang.hmcl.ui.main;

import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Verifies that the appearance controls resize together above the primary launch button.
@NotNullByDefault
@EnabledIf("org.jackhuang.hmcl.JavaFXLauncher#isStarted")
final class LaunchColumnLayoutTest {
    /// Keeps the model and toolbar centered and clear of the launch button at both heights.
    @Test
    void centersAndScalesAppearanceControls() throws Exception {
        FutureTask<Void> test = new FutureTask<>(() -> {
            Region preview = sizedRegion(224, 224);
            HBox toolbar = new HBox(sizedRegion(28, 28), sizedRegion(28, 28), sizedRegion(28, 28));
            toolbar.setAlignment(javafx.geometry.Pos.CENTER);
            VBox card = new VBox(preview, toolbar);

            Region primary = sizedRegion(200, 57);
            Region switcher = sizedRegion(30, 57);
            VBox column = MainPage.createLaunchColumn(card, new HBox(primary, switcher), switcher);
            new Scene(column);
            double largeToolbarWidth = checkLayout(column, card, preview, toolbar, primary, 400);
            double smallToolbarWidth = checkLayout(column, card, preview, toolbar, primary, 200);
            assertTrue(smallToolbarWidth < largeToolbarWidth);
            return null;
        });
        Platform.runLater(test);
        test.get(10, TimeUnit.SECONDS);
    }

    /// Checks the visible bounds and returns the scaled toolbar width.
    private static double checkLayout(VBox column, VBox card, Node preview, HBox toolbar, Region primary, double height) {
        column.applyCss();
        column.resize(230, height);
        column.layout();
        column.layout();

        Bounds launch = primary.localToScene(primary.getLayoutBounds());
        Bounds model = preview.localToScene(preview.getLayoutBounds());
        Bounds controls = toolbar.localToScene(toolbar.getLayoutBounds());
        assertEquals(launch.getCenterX(), model.getCenterX(), 1);
        assertEquals(launch.getCenterX(), controls.getCenterX(), 1);
        assertEquals(8, launch.getMinY() - controls.getMaxY(), 1);
        assertTrue(card.getScaleX() > 0);
        assertEquals(card.getScaleX(), model.getWidth() / preview.getLayoutBounds().getWidth(), 0.001);
        assertEquals(card.getScaleX(), controls.getWidth() / toolbar.getWidth(), 0.001);
        return controls.getWidth();
    }

    /// Creates a region whose minimum, preferred, and maximum dimensions are identical.
    private static Region sizedRegion(double width, double height) {
        Region region = new Region();
        region.setMinSize(width, height);
        region.setPrefSize(width, height);
        region.setMaxSize(width, height);
        return region;
    }
}
