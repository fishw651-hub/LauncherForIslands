// SPDX-FileCopyrightText: Copyright (C) 2021 The HMCL Authors
// SPDX-License-Identifier: GPL-3.0-or-later WITH AdditionRef-HMCL
package org.jackhuang.hmcl.ui.main;

import com.google.gson.annotations.SerializedName;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import org.jackhuang.hmcl.Metadata;
import org.jackhuang.hmcl.task.Schedulers;
import org.jackhuang.hmcl.task.Task;
import org.jackhuang.hmcl.ui.ScrollUtils;
import org.jackhuang.hmcl.ui.construct.ComponentList;
import org.jackhuang.hmcl.ui.construct.LineButton;
import org.jackhuang.hmcl.ui.construct.SpinnerPane;
import org.jackhuang.hmcl.util.gson.JsonSerializable;
import org.jackhuang.hmcl.util.io.HttpRequest;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import static org.jackhuang.hmcl.util.gson.JsonUtils.listTypeOf;
import static org.jackhuang.hmcl.util.i18n.I18n.i18n;
import static org.jackhuang.hmcl.util.logging.Logger.LOG;

/// Displays HMCL documentation links with a persistent notice about their scope.
public class HelpPage extends BorderPane {

    /// Holds the documentation link and the categories retrieved from HMCL.
    private final VBox content;
    /// Displays the help content or its loading and retry controls below the notice.
    private final SpinnerPane topics = new SpinnerPane();

    /// Builds the notice and requests the remote documentation index.
    public HelpPage() {
        Label notice = new Label(i18n("help.islands_documentation_notice"));
        notice.getStyleClass().add("subtitle-label");
        notice.setWrapText(true);
        BorderPane.setMargin(notice, new Insets(12, 12, 4, 12));
        setTop(notice);

        content = new VBox();
        content.getStyleClass().add("spinner-pane-content");
        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        ScrollUtils.installSmoothScrolling(scrollPane);
        topics.setContent(scrollPane);
        setCenter(topics);

        var docPane = LineButton.createExternalLinkButton(Metadata.DOCS_URL);
        docPane.setLargeTitle(true);
        docPane.setTitle(i18n("help.doc"));
        docPane.setSubtitle(i18n("help.detail"));

        ComponentList doc = new ComponentList();
        doc.getContent().setAll(docPane);
        content.getChildren().add(doc);

        loadHelp();
    }

    /// Fetches the documentation categories and populates links on the JavaFX thread.
    private void loadHelp() {
        topics.showSpinner();
        Task.supplyAsync(() -> HttpRequest.GET(Metadata.DOCS_URL + "/index.json").getJson(listTypeOf(HelpCategory.class)))
            .whenComplete(Schedulers.javafx(), (@Nullable List<HelpCategory> helpCategories, @Nullable Exception exception) -> {
                if (exception != null || helpCategories == null) {
                    if (exception != null) {
                        LOG.warning("Failed to load help page: ", exception);
                    } else {
                        LOG.warning("The help page index is missing.");
                    }
                    showLoadFailure();
                    return;
                }

                try {
                    List<Node> nodes = new ArrayList<>();

                    for (HelpCategory category : helpCategories) {
                        ComponentList categoryPane = new ComponentList();

                        for (Help help : category.items()) {
                            var item = LineButton.createExternalLinkButton(help.url());
                            item.setLargeTitle(true);
                            item.setTitle(help.title());
                            item.setSubtitle(help.subtitle());

                            categoryPane.getContent().add(item);
                        }

                        nodes.add(ComponentList.createComponentListTitle(category.title()));
                        nodes.add(categoryPane);
                    }

                    content.getChildren().addAll(nodes);

                    topics.hideSpinner();
                } catch (Exception e) {
                    LOG.warning("Failed to display help page: ", e);
                    showLoadFailure();
                }
            }).start();
    }

    /// Shows a retry action below the documentation notice.
    private void showLoadFailure() {
        topics.setFailedReason(i18n("download.failed.refresh"));
        topics.setOnFailedAction(e -> loadHelp());
        topics.setLoading(false);
    }

    /// A titled group of links in the remote index.
    @JsonSerializable
    private record HelpCategory(
            @SerializedName("title") String title,
            @SerializedName("items") List<Help> items) {
    }

    /// One link and its descriptive text in the remote index.
    @JsonSerializable
    private record Help(
            @SerializedName("title") String title,
            @SerializedName("subtitle") String subtitle,
            @SerializedName("url") String url) {
    }
}
