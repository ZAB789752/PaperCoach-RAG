package com.campus.paper.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.stage.StageStyle;
import javafx.scene.input.MouseButton;
import javafx.scene.effect.ColorAdjust;
import javafx.scene.image.ImageView;
import javafx.scene.paint.Color;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** JavaFX 桌面客户端：覆盖选题、提纲、正文、文献、查重、检查、版本、协作、AI 与导出。 */
public class DesktopApp extends Application {

    private final ApiClient api = new ApiClient();

    private Stage stage;
    private double dragX;
    private double dragY;
    private boolean windowMaximized;
    private HBox topActions;
    private final ListView<JsonNode> topicList = new ListView<>();
    private final Label status = new Label("就绪");
    private Label topicCount;
    private final TextField topicFilter = new TextField();
    private final List<JsonNode> allTopics = new ArrayList<>();
    private Label breadcrumb;
    private final TabPane tabs = new TabPane();

    private long topicId;
    private JsonNode detail;
    private JsonNode outlineArray;
    private List<JsonNode> users = new ArrayList<>();

    private final VBox overviewBox = new VBox(12);
    private final TableView<JsonNode> milestoneTable = new TableView<>();

    private final TreeView<String> outlineTree = new TreeView<>();
    private final Map<TreeItem<String>, JsonNode> outlineNodes = new HashMap<>();

    private final ComboBox<JsonNode> sectionBox = new ComboBox<>();
    private final TextArea editor = new TextArea();
    private final Label editorInfo = new Label("未选择章节");
    private final PauseTransition autosave = new PauseTransition(Duration.seconds(1.2));
    private long editingSectionId;
    private String lastSaved = "";
    private long editorRevision;
    private JsonNode editingRow;
    private boolean switchingBack;
    private boolean loadingEditor;

    private final TableView<JsonNode> refTable = new TableView<>();
    private final TextField refAuthors = new TextField();
    private final TextField refTitle = new TextField();
    private final TextField refSource = new TextField();
    private final TextField refYear = new TextField();
    private final ComboBox<String> refType = new ComboBox<>();

    private final Label dupSummary = new Label("尚未查重");
    private final TableView<JsonNode> dupTable = new TableView<>();
    private final TextArea dupDetail = new TextArea();

    private final TextArea checkOutput = new TextArea();

    private final TableView<JsonNode> versionTable = new TableView<>();
    private final TextArea diffArea = new TextArea();

    private final TableView<JsonNode> ownerTable = new TableView<>();
    private final ComboBox<JsonNode> ownerBox = new ComboBox<>();
    private final TableView<JsonNode> commentTable = new TableView<>();
    private final TableView<JsonNode> feedbackTable = new TableView<>();
    private final ComboBox<JsonNode> aiSectionBox = new ComboBox<>();
    private final TextArea aiOutput = new TextArea();

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        autosave.setOnFinished(e -> saveSectionAsync());

        BorderPane root = new BorderPane();
        BorderPane topBar = buildTopBar();
        VBox sideBar = buildSideBar();
        TabPane centerTabs = buildTabs();
        HBox statusBar = buildStatusBar();
        root.setTop(topBar);
        root.setLeft(sideBar);
        root.setCenter(centerTabs);
        root.setBottom(statusBar);

        Rectangle2D wb = windowBounds();
        Scene scene = new Scene(root, wb.getWidth(), wb.getHeight());
        scene.setFill(Color.web("#050607"));
        scene.getStylesheets().add(getClass().getResource("/app.css").toExternalForm());
        stage.initStyle(StageStyle.UNDECORATED);
        stage.setScene(scene);
        stage.setTitle("课程论文写作协作系统");
        java.net.URL iconUrl = getClass().getResource("/app.png");
        if (iconUrl != null) {
            stage.getIcons().add(new Image(iconUrl.toExternalForm()));
        }

        applyWindowed();
        stage.show();
        loadUsers();
        loadTopics();
    }

    /** 开场视频收尾后：主界面整体淡入，顶栏、侧栏、标签页、状态栏错峰浮现。 */
    private void playEnterAnimation(BorderPane root, BorderPane topBar, VBox sideBar,
                                    TabPane centerTabs, HBox statusBar) {
        root.setOpacity(0);
        topBar.setTranslateY(-10);
        sideBar.setTranslateX(-30);
        centerTabs.setOpacity(0);
        statusBar.setOpacity(0);
        statusBar.setTranslateY(12);

        // 整体慢慢亮起，和视频的黑场咬合
        FadeTransition rootFade = new FadeTransition(Duration.millis(950), root);
        rootFade.setFromValue(0);
        rootFade.setToValue(1);
        rootFade.play();

        TranslateTransition topMove = new TranslateTransition(Duration.millis(760), topBar);
        topMove.setFromY(-10);
        topMove.setToY(0);
        topMove.setDelay(Duration.millis(140));
        topMove.play();

        TranslateTransition sideMove = new TranslateTransition(Duration.millis(820), sideBar);
        sideMove.setFromX(-30);
        sideMove.setToX(0);
        sideMove.setDelay(Duration.millis(280));
        sideMove.play();

        // 顶栏按钮逐个浮现
        if (topActions != null) {
            int index = 0;
            for (Node node : topActions.getChildren()) {
                node.setOpacity(0);
                FadeTransition itemFade = new FadeTransition(Duration.millis(420), node);
                itemFade.setFromValue(0);
                itemFade.setToValue(1);
                itemFade.setDelay(Duration.millis(260 + index * 80L));
                itemFade.play();
                index++;
            }
        }

        FadeTransition centerFade = new FadeTransition(Duration.millis(820), centerTabs);
        centerFade.setFromValue(0);
        centerFade.setToValue(1);
        centerFade.setDelay(Duration.millis(540));
        centerFade.play();

        FadeTransition statusFade = new FadeTransition(Duration.millis(600), statusBar);
        statusFade.setFromValue(0);
        statusFade.setToValue(1);
        statusFade.setDelay(Duration.millis(780));
        statusFade.play();

        TranslateTransition statusMove = new TranslateTransition(Duration.millis(600), statusBar);
        statusMove.setFromY(12);
        statusMove.setToY(0);
        statusMove.setDelay(Duration.millis(780));
        statusMove.play();
    }

    // ---------------- 布局 ----------------

    private BorderPane buildTopBar() {
        breadcrumb = new Label("工作台 / 概览");
        breadcrumb.getStyleClass().add("breadcrumb");

        Button refresh = flatButton("刷新", this::reloadAll);
        Button citation = flatButton("引用校验", this::runCitation);
        Button format = flatButton("格式检查", this::runFormat);
        Button dup = flatButton("查重自查", this::runDup);
        dup.getStyleClass().add("solid");
        MenuButton more = new MenuButton("更多");
        more.getStyleClass().add("flat-menu");
        more.getItems().addAll(
                menuItem("分配给我的章节", this::assignedEditor),
                menuItem("智能诊断", this::runAiStructure),
                menuItem("保存版本", this::saveVersion),
                new SeparatorMenuItem(),
                menuItem("导出 Word", () -> exportFile("docx")),
                menuItem("导出 PDF", () -> exportFile("pdf")),
                menuItem("导出 Markdown", () -> exportFile("md")));

        topActions = new HBox(4, refresh, citation, format, dup, more);
        topActions.setAlignment(Pos.CENTER_RIGHT);

        Button min = winButton("\u2014", false);
        Button max = winButton("\u25A1", false);
        Button close = winButton("\u2715", true);
        min.setOnAction(e -> stage.setIconified(true));
        max.setOnAction(e -> toggleMaximize());
        close.setOnAction(e -> Platform.exit());
        HBox win = new HBox(2, min, max, close);
        win.setAlignment(Pos.CENTER_RIGHT);

        HBox right = new HBox(14, topActions, win);
        right.setAlignment(Pos.CENTER_RIGHT);

        BorderPane bar = new BorderPane();
        bar.setLeft(breadcrumb);
        bar.setRight(right);
        bar.getStyleClass().add("top-bar");
        BorderPane.setAlignment(breadcrumb, Pos.CENTER_LEFT);
        BorderPane.setAlignment(right, Pos.CENTER_RIGHT);

        bar.setOnMousePressed(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                dragX = e.getScreenX() - stage.getX();
                dragY = e.getScreenY() - stage.getY();
            }
        });
        bar.setOnMouseDragged(e -> {
            if (e.isPrimaryButtonDown()) {
                stage.setX(e.getScreenX() - dragX);
                stage.setY(e.getScreenY() - dragY);
            }
        });
        bar.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                toggleMaximize();
            }
        });
        return bar;
    }

    private Button flatButton(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("flat");
        button.setOnAction(e -> action.run());
        return button;
    }

    private Button winButton(String glyph, boolean close) {
        Button button = new Button(glyph);
        button.getStyleClass().add(close ? "win-close" : "win-btn");
        button.setFocusTraversable(false);
        return button;
    }

    /** 居中的普通窗口，不再占满屏幕。 */
    private void applyWindowed() {
        Rectangle2D wb = windowBounds();
        stage.setX(wb.getMinX());
        stage.setY(wb.getMinY());
        stage.setWidth(wb.getWidth());
        stage.setHeight(wb.getHeight());
        windowMaximized = false;
    }

    /** 开屏与主界面共用同一块窗口区域，切换时才不会跳动。 */
    private Rectangle2D windowBounds() {
        Rectangle2D vb = Screen.getPrimary().getVisualBounds();
        double w = Math.min(1280, vb.getWidth() * 0.92);
        double h = Math.min(820, vb.getHeight() * 0.90);
        return new Rectangle2D(vb.getMinX() + (vb.getWidth() - w) / 2,
                vb.getMinY() + (vb.getHeight() - h) / 2, w, h);
    }

    /** 无边框窗口的最大化 / 还原。 */
    private void toggleMaximize() {
        Rectangle2D vb = Screen.getPrimary().getVisualBounds();
        if (windowMaximized) {
            applyWindowed();
        } else {
            stage.setX(vb.getMinX());
            stage.setY(vb.getMinY());
            stage.setWidth(vb.getWidth());
            stage.setHeight(vb.getHeight());
            windowMaximized = true;
        }
    }

    private MenuItem menuItem(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(e -> action.run());
        return item;
    }

    private VBox buildSideBar() {
        ImageView mark = new ImageView();
        try (java.io.InputStream in = getClass().getResourceAsStream("/app.png")) {
            if (in != null) {
                mark.setImage(new Image(in));
                mark.setFitWidth(24);
                mark.setFitHeight(24);
                mark.setSmooth(true);
                mark.setEffect(new ColorAdjust(0, -1, -0.58, 0));
            }
        } catch (Exception ignored) {
        }
        Label brandName = new Label("课程论文");
        brandName.getStyleClass().add("brand-name");
        Label brandSub = new Label("写作协作系统");
        brandSub.getStyleClass().add("brand-sub");
        VBox brandText = new VBox(1, brandName, brandSub);
        HBox brand = new HBox(9, mark, brandText);
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.getStyleClass().add("brand-box");

        topicFilter.setPromptText("搜索报告、章节…");
        topicFilter.getStyleClass().add("side-search");
        topicFilter.textProperty().addListener((o, ov, nv) -> applyTopicFilter());

        Label label = new Label("最近编辑");
        label.getStyleClass().add("side-label");
        Label count = new Label("0 篇");
        count.getStyleClass().add("side-count");
        topicCount = count;
        HBox labelRow = new HBox(label, new Region(), count);
        labelRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(labelRow.getChildren().get(1), Priority.ALWAYS);
        labelRow.getStyleClass().add("side-label-row");

        topicList.getStyleClass().add("topic-list");
        topicList.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(JsonNode n, boolean empty) {
                super.updateItem(n, empty);
                if (empty || n == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Label t = new Label(s(n, "title"));
                t.setWrapText(true);
                t.getStyleClass().add("topic-title");
                Label m = new Label(s(n, "student") + " · " + i(n, "words") + " 字 · "
                        + i(n, "sectionCount") + " 章");
                m.getStyleClass().add("topic-meta");
                setGraphic(new VBox(3, t, m));
            }
        });
        topicList.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> {
            if (nv != null) {
                loadTopic(nv.path("topicId").asLong());
            }
        });

        HBox tools = new HBox(4,
                btn("新建", this::createTopic),
                btn("编辑", this::editTopic),
                btn("删除", this::deleteTopic));
        tools.getStyleClass().add("side-tools");

        VBox box = new VBox(9, brand, topicFilter, labelRow, topicList, tools);
        box.getStyleClass().add("side");
        box.setPrefWidth(272);
        VBox.setVgrow(topicList, Priority.ALWAYS);
        return box;
    }

    private TabPane buildTabs() {
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getStyleClass().add("main-tabs");
        tabs.getTabs().addAll(
                tab("概览", overviewTab()),
                tab("提纲", outlineTab()),
                tab("正文", textTab()),
                tab("文献", refsTab()),
                tab("查重", dupTab()),
                tab("检查", checkTab()),
                tab("版本", versionTab()),
                tab("协作", collabTab()),
                tab("智能助手", aiTab()),
                tab("导出", exportTab()));
        tabs.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> {
            if (nv != null && breadcrumb != null) {
                breadcrumb.setText("工作台 / " + nv.getText());
            }
        });
        return tabs;
    }

    private HBox buildStatusBar() {
        Label version = new Label("桌面版 0.1 · JavaFX");
        version.getStyleClass().add("hint");
        HBox box = new HBox(10, status, new Region(), version, new Label("后端：" + api.base()));
        HBox.setHgrow(box.getChildren().get(1), Priority.ALWAYS);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("status-bar");
        return box;
    }

    private Tab tab(String name, Region content) {
        Tab t = new Tab(name, content);
        t.setClosable(false);
        return t;
    }

    // ---------------- 概览 ----------------

    private Region overviewTab() {
        overviewBox.setPadding(new Insets(0));
        overviewBox.setSpacing(0);
        ScrollPane scroll = new ScrollPane(overviewBox);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("page-scroll");
        return scroll;
    }

    private void renderOverview() {
        overviewBox.getChildren().clear();
        if (detail == null) {
            overviewBox.getChildren().add(hint("请选择左侧报告"));
            return;
        }

        Label title = new Label(s(detail, "title"));
        title.getStyleClass().add("doc-title");
        title.setWrapText(true);
        VBox.setMargin(title, new Insets(0, 0, 10, 0));

        Label meta = new Label(s(detail, "student") + "      " + s(detail, "field") + "     导师 "
                + s(detail, "advisor") + "     " + s(detail, "courseName"));
        meta.getStyleClass().add("doc-meta");
        VBox.setMargin(meta, new Insets(0, 0, 24, 0));

        HBox stats = new HBox(
                statBlock("正文字数", i(detail, "words") + " / " + i(detail, "targetWords")),
                statBlock("章节", String.valueOf(i(detail, "sectionCount"))),
                statBlock("参考文献", String.valueOf(i(detail, "refCount"))),
                statBlock("最近重复率", dupRateText(detail.get("latestCheck"))));
        stats.getStyleClass().add("stat-row");
        VBox.setMargin(stats, new Insets(0, 0, 26, 0));

        double ratio = Math.min(1.0, i(detail, "words")
                / (double) Math.max(1, i(detail, "targetWords")));
        Label pLabel = new Label("目标字数完成度");
        pLabel.getStyleClass().add("doc-progress-label");
        Label pValue = new Label(Math.round(ratio * 100) + "%");
        pValue.getStyleClass().add("doc-progress-value");
        HBox pHead = new HBox(pLabel, new Region(), pValue);
        HBox.setHgrow(pHead.getChildren().get(1), Priority.ALWAYS);
        ProgressBar bar = new ProgressBar(ratio);
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.getStyleClass().add("doc-progress");
        VBox progress = new VBox(8, pHead, bar);
        VBox.setMargin(progress, new Insets(0, 0, 30, 0));

        Label h2 = new Label("写作里程碑");
        h2.getStyleClass().add("doc-h2");
        VBox.setMargin(h2, new Insets(0, 0, 6, 0));

        VBox milestones = new VBox();
        JsonNode ms = detail.get("milestones");
        if (ms != null && ms.isArray() && ms.size() > 0) {
            for (JsonNode m : ms) {
                milestones.getChildren().add(milestoneRow(m));
            }
        } else {
            milestones.getChildren().add(hint("暂无里程碑"));
        }

        VBox content = new VBox(title, meta, stats, progress, h2, milestones);
        content.getStyleClass().add("doc-content");
        content.setPadding(new Insets(30, 36, 36, 36));
        HBox.setHgrow(content, Priority.ALWAYS);

        HBox body = new HBox(content, buildOverviewAside());
        body.getStyleClass().add("doc-body");
        overviewBox.getChildren().add(body);
    }

    private VBox statBlock(String key, String value) {
        Label v = new Label(value);
        v.getStyleClass().add("stat-value");
        Label k = new Label(key);
        k.getStyleClass().add("stat-key");
        VBox box = new VBox(4, v, k);
        box.getStyleClass().add("stat-block");
        box.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private HBox milestoneRow(JsonNode m) {
        boolean done = i(m, "status") == 1;
        Label check = new Label(done ? "\u2713" : "");
        check.getStyleClass().add("ms-check");
        if (done) {
            check.getStyleClass().add("done");
        }
        Label name = new Label(s(m, "name"));
        name.getStyleClass().add("ms-name");
        Label due = new Label(s(m, "dueDate"));
        due.getStyleClass().add("ms-due");
        Label state = new Label(done ? "已完成" : "未完成");
        state.getStyleClass().add("ms-state");
        if (done) {
            state.getStyleClass().add("done");
        }
        HBox row = new HBox(11, check, name, new Region(), due, state);
        HBox.setHgrow(row.getChildren().get(2), Priority.ALWAYS);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("ms-row");
        row.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                toggleMilestone(m);
            }
        });
        return row;
    }

    private VBox buildOverviewAside() {
        Label h1 = new Label("目录");
        h1.getStyleClass().add("aside-h");
        VBox toc = new VBox();
        if (outlineArray != null && outlineArray.isArray()) {
            int n = 0;
            for (JsonNode node : outlineArray) {
                if (n >= 8) {
                    break;
                }
                Label item = new Label(s(node, "nodeNo") + "  " + s(node, "title"));
                item.getStyleClass().add("toc-item");
                item.setMaxWidth(Double.MAX_VALUE);
                toc.getChildren().add(item);
                n++;
            }
        }
        if (toc.getChildren().isEmpty()) {
            Label empty = new Label("暂无目录");
            empty.getStyleClass().add("toc-item");
            toc.getChildren().add(empty);
        }

        Label h2 = new Label("状态");
        h2.getStyleClass().add("aside-h");
        Label st1 = new Label("当前：" + statusText(i(detail, "status"))
                + " · 里程碑 " + doneMilestones() + "/" + totalMilestones());
        st1.getStyleClass().add("aside-text");
        st1.setWrapText(true);
        Label st2 = new Label("最近查重：" + dupRateText(detail.get("latestCheck")));
        st2.getStyleClass().add("aside-text");
        st2.setWrapText(true);

        VBox aside = new VBox(8, h1, toc, h2, st1, st2);
        aside.getStyleClass().add("doc-aside");
        aside.setPrefWidth(250);
        aside.setMinWidth(250);
        aside.setMaxHeight(Double.MAX_VALUE);
        VBox.setMargin(h2, new Insets(26, 0, 0, 0));
        return aside;
    }

    private int totalMilestones() {
        JsonNode ms = detail == null ? null : detail.get("milestones");
        return ms != null && ms.isArray() ? ms.size() : 0;
    }

    private int doneMilestones() {
        JsonNode ms = detail == null ? null : detail.get("milestones");
        int done = 0;
        if (ms != null && ms.isArray()) {
            for (JsonNode m : ms) {
                if (i(m, "status") == 1) {
                    done++;
                }
            }
        }
        return done;
    }

    private VBox statCard(String key, String value) {
        Label k = new Label(key);
        k.getStyleClass().add("stat-key");
        Label v = new Label(value);
        v.getStyleClass().add("stat-value");
        VBox box = new VBox(4, k, v);
        box.getStyleClass().add("stat-card");
        box.setMinWidth(168);
        box.setPrefWidth(168);
        return box;
    }

    private void toggleMilestone(JsonNode m) {
        int next = i(m, "status") == 1 ? 0 : 1;
        call("更新里程碑", () -> api.post("/api/milestones/" + m.path("milestoneId").asLong() + "/status",
                Map.of("status", next)), r -> reloadDetail());
    }

    // ---------------- 提纲 ----------------

    private VBox outlineTab() {
        outlineTree.setShowRoot(true);
        HBox tools = new HBox(6,
                btn("新增", this::addOutline),
                btn("重命名", this::renameOutline),
                btn("删除", this::deleteOutline),
                btn("上移", () -> moveOutline(-1)),
                btn("下移", () -> moveOutline(1)),
                btn("升级", this::indentOutline),
                btn("降级", this::outdentOutline),
                btn("同步章节", this::applyOutline));
        VBox box = new VBox(10, tools, outlineTree);
        box.setPadding(new Insets(14));
        VBox.setVgrow(outlineTree, Priority.ALWAYS);
        return box;
    }

    private void renderOutline() {
        TreeItem<String> root = new TreeItem<>("全部章节");
        root.setExpanded(true);
        outlineNodes.clear();
        if (outlineArray != null && outlineArray.isArray()) {
            for (JsonNode n : outlineArray) {
                addOutlineNode(root, n);
            }
        }
        outlineTree.setRoot(root);
    }

    private void addOutlineNode(TreeItem<String> parent, JsonNode n) {
        String label = s(n, "nodeNo") + "  " + s(n, "title");
        TreeItem<String> item = new TreeItem<>(label);
        item.setExpanded(true);
        outlineNodes.put(item, n);
        parent.getChildren().add(item);
        JsonNode children = n.get("children");
        if (children != null && children.isArray()) {
            for (JsonNode c : children) {
                addOutlineNode(item, c);
            }
        }
    }

    private JsonNode selectedOutlineNode() {
        TreeItem<String> item = outlineTree.getSelectionModel().getSelectedItem();
        return item == null ? null : outlineNodes.get(item);
    }

    private void addOutline() {
        JsonNode parent = selectedOutlineNode();
        String title = input("新增提纲节点", "标题");
        if (title == null || title.isBlank()) {
            return;
        }
        ObjectNode body = api.mapper().createObjectNode();
        if (parent != null) {
            body.put("parentId", parent.path("nodeId").asLong());
        } else {
            body.putNull("parentId");
        }
        body.put("title", title);
        body.put("note", "");
        call("新增提纲", () -> api.post("/api/topics/" + topicId + "/outline", body), r -> reloadOutline());
    }

    private void renameOutline() {
        JsonNode node = selectedOutlineNode();
        if (node == null) {
            warn("请先选中一个提纲节点");
            return;
        }
        String title = input("修改标题", "标题", s(node, "title"));
        if (title == null || title.isBlank()) {
            return;
        }
        ObjectNode body = api.mapper().createObjectNode();
        if (node.hasNonNull("parentId")) {
            body.put("parentId", node.get("parentId").asLong());
        } else {
            body.putNull("parentId");
        }
        body.put("title", title);
        body.put("note", s(node, "note"));
        call("重命名", () -> api.put("/api/outline/" + node.path("nodeId").asLong(), body), r -> reloadOutline());
    }

    private void deleteOutline() {
        JsonNode node = selectedOutlineNode();
        if (node == null) {
            return;
        }
        if (!confirm("删除提纲节点及其子节点？")) {
            return;
        }
        call("删除提纲", () -> api.delete("/api/outline/" + node.path("nodeId").asLong()), r -> reloadOutline());
    }

    private void moveOutline(int delta) {
        JsonNode node = selectedOutlineNode();
        if (node == null || outlineArray == null) {
            return;
        }
        long parentId = node.hasNonNull("parentId") ? node.get("parentId").asLong() : 0;
        List<JsonNode> siblings = siblingsOf(parentId);
        int idx = indexOf(siblings, node.path("nodeId").asLong());
        int target = idx + delta;
        if (idx < 0 || target < 0 || target >= siblings.size()) {
            return;
        }
        ObjectNode body = api.mapper().createObjectNode();
        body.put("nodeId", node.path("nodeId").asLong());
        if (parentId == 0) {
            body.putNull("parentId");
        } else {
            body.put("parentId", parentId);
        }
        body.put("index", target);
        call("移动提纲", () -> api.post("/api/topics/" + topicId + "/outline/move", body), r -> reloadOutline());
    }

    private void indentOutline() {
        JsonNode node = selectedOutlineNode();
        if (node == null || !node.hasNonNull("parentId")) {
            return;
        }
        JsonNode parent = findNode(outlineArray, node.get("parentId").asLong());
        if (parent == null || !parent.hasNonNull("parentId")) {
            return;
        }
        long grandId = parent.get("parentId").asLong();
        List<JsonNode> siblings = siblingsOf(grandId);
        int idx = indexOf(siblings, parent.path("nodeId").asLong());
        moveTo(node.path("nodeId").asLong(), grandId, idx + 1);
    }

    private void outdentOutline() {
        JsonNode node = selectedOutlineNode();
        if (node == null) {
            return;
        }
        long parentId = node.hasNonNull("parentId") ? node.get("parentId").asLong() : 0;
        List<JsonNode> siblings = siblingsOf(parentId);
        int idx = indexOf(siblings, node.path("nodeId").asLong());
        if (idx <= 0) {
            warn("前面没有同级节点，无法降级");
            return;
        }
        JsonNode prev = siblings.get(idx - 1);
        moveTo(node.path("nodeId").asLong(), prev.path("nodeId").asLong(), 0);
    }

    private void moveTo(long nodeId, long parentId, int index) {
        ObjectNode body = api.mapper().createObjectNode();
        body.put("nodeId", nodeId);
        if (parentId == 0) {
            body.putNull("parentId");
        } else {
            body.put("parentId", parentId);
        }
        body.put("index", index);
        call("调整层级", () -> api.post("/api/topics/" + topicId + "/outline/move", body), r -> reloadOutline());
    }

    private List<JsonNode> siblingsOf(long parentId) {
        List<JsonNode> out = new ArrayList<>();
        if (parentId == 0) {
            if (outlineArray != null) {
                outlineArray.forEach(out::add);
            }
            return out;
        }
        JsonNode parent = findNode(outlineArray, parentId);
        if (parent != null && parent.has("children")) {
            parent.get("children").forEach(out::add);
        }
        return out;
    }

    private JsonNode findNode(JsonNode arr, long id) {
        if (arr == null || !arr.isArray()) {
            return null;
        }
        for (JsonNode n : arr) {
            if (n.path("nodeId").asLong() == id) {
                return n;
            }
            JsonNode found = findNode(n.get("children"), id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private int indexOf(List<JsonNode> list, long id) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).path("nodeId").asLong() == id) {
                return i;
            }
        }
        return -1;
    }

    private void applyOutline() {
        call("同步章节", () -> api.post("/api/topics/" + topicId + "/outline/apply", null),
                r -> {
                    info("同步完成：新增 " + i(r, "created") + "，更新 " + i(r, "updated")
                            + "，共 " + i(r, "total") + " 个章节");
                    reloadDetail();
                });
    }

    // ---------------- 正文 ----------------

    private BorderPane textTab() {
        sectionBox.setCellFactory(v -> sectionCell());
        sectionBox.setButtonCell(sectionCell());
        sectionBox.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> {
            if (nv == null) {
                return;
            }
            if (switchingBack) return;
            if (!saveIfDirty()) {
                switchingBack=true;
                sectionBox.getSelectionModel().select(ov);
                switchingBack=false;
                return;
            }
            loadEditor(nv);
        });

        Button save = btn("立即保存", this::saveSectionAsync);
        HBox top = new HBox(10, new Label("章节"), sectionBox, save, editorInfo);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(10, 14, 10, 14));
        HBox.setHgrow(sectionBox, Priority.ALWAYS);

        editor.setWrapText(true);
        editor.setPadding(new Insets(14));
        editor.getStyleClass().add("editor");
        editor.textProperty().addListener((o, ov, nv) -> {
            if (!loadingEditor) {
                autosave.playFromStart();
                editorInfo.setText("编辑中，稍后自动保存");
            }
        });

        BorderPane pane = new BorderPane();
        pane.setTop(top);
        pane.setCenter(editor);
        BorderPane.setMargin(editor, new Insets(0, 14, 14, 14));
        return pane;
    }

    private ListCell<JsonNode> sectionCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(JsonNode n, boolean empty) {
                super.updateItem(n, empty);
                setText(empty || n == null ? "" : s(n, "sectionNo") + "  " + s(n, "heading"));
            }
        };
    }

    private void fillSections() {
        ObservableList<JsonNode> list = FXCollections.observableArrayList();
        if (detail != null && detail.has("sections")) {
            detail.get("sections").forEach(list::add);
        }
        sectionBox.setItems(list);
        aiSectionBox.setItems(list);
        if (!list.isEmpty()) {
            sectionBox.getSelectionModel().select(0);
        } else {
            editor.clear();
            editingSectionId = 0;
            editorInfo.setText("该报告还没有章节");
        }
    }

    private void loadEditor(JsonNode section) {
        loadingEditor = true;
        editingRow=section;
        editorRevision=section.path("revision").asLong();
        editingSectionId = section.path("sectionId").asLong();
        String content = s(section, "content");
        editor.setText(content);
        lastSaved = content;
        editorInfo.setText("字数 " + content.length() + " · 自动保存已开启");
        loadingEditor = false;
    }

    private boolean saveIfDirty() {
        if(editingSectionId==0 || editor.getText().equals(lastSaved)) return true;
        String text=editor.getText();
        try {
            var result=api.put("/api/sections/"+editingSectionId+"?embed=false",
                    Map.of("content",text,"revision",editorRevision));
            accepted(result,text);
            return true;
        } catch(Exception e) {
            editorInfo.setText("未保存，请复制草稿并刷新");
            fail(e);
            return false;
        }
    }

    private void accepted(JsonNode result,String text) {
        editorRevision=result.path("revision").asLong();
        lastSaved=text;
        if(editingRow instanceof com.fasterxml.jackson.databind.node.ObjectNode obj)
            obj.put("content",text).put("revision",editorRevision).put("wordCount",i(result,"wordCount"));
        editorInfo.setText("已保存 · "+i(result,"wordCount")+" 字");
    }

    private void saveSectionAsync() {
        if(editingSectionId==0 || editor.getText().equals(lastSaved)) return;
        long id=editingSectionId;
        String text=editor.getText();
        long revision=editorRevision;
        editorInfo.setText("正在保存…");
        sectionBox.setDisable(true);
        var task=new javafx.concurrent.Task<JsonNode>(){
            protected JsonNode call(){
                return api.put("/api/sections/"+id+"?embed=true", Map.of("content",text,"revision",revision));
            }
        };
        task.setOnSucceeded(e->{
            sectionBox.setDisable(false);
            if(editingSectionId==id && editorRevision==revision) {
                accepted(task.getValue(),text);
                if(!editor.getText().equals(text)) autosave.playFromStart();
            }
        });
        task.setOnFailed(e->{
            sectionBox.setDisable(false);
            editorInfo.setText("未保存，请保留草稿并刷新");
            fail(new RuntimeException(task.getException().getMessage()));
        });
        if(saving!=null && !saving.isDone()) return;
        saving=task;
        Thread worker=new Thread(task,"save-section");
        worker.setDaemon(true);
        worker.start();
    }

    private javafx.concurrent.Task<JsonNode> saving;

    // ---------------- 文献 ----------------

    private VBox refsTab() {
        refTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        refTable.setFixedCellSize(32);
        refTable.setPlaceholder(new Label("还没有参考文献"));
        refTable.getColumns().add(col("序号", n -> String.valueOf(i(n, "refNo")), 60));
        refTable.getColumns().add(col("作者", n -> s(n, "authors"), 160));
        refTable.getColumns().add(col("题名", n -> s(n, "title"), 280));
        refTable.getColumns().add(col("来源", n -> s(n, "source"), 160));
        refTable.getColumns().add(col("年份", n -> s(n, "pubYear"), 70));
        refTable.getColumns().add(col("类型", n -> s(n, "refType"), 70));
        refTable.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> {
            if (nv != null) {
                fillRefForm(nv);
            }
        });

        refType.getItems().addAll("J", "M", "C", "D", "S", "EB/OL");
        refType.getSelectionModel().select("J");
        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(8);
        form.addRow(0, new Label("类型"), refType, new Label("年份"), refYear);
        form.addRow(1, new Label("作者"), refAuthors);
        form.addRow(2, new Label("题名"), refTitle);
        form.addRow(3, new Label("来源"), refSource);
        GridPane.setHgrow(refAuthors, Priority.ALWAYS);
        GridPane.setHgrow(refTitle, Priority.ALWAYS);
        GridPane.setHgrow(refSource, Priority.ALWAYS);

        HBox tools = new HBox(6,
                btn("新增", this::addRef),
                btn("保存修改", this::updateRef),
                btn("删除", this::deleteRef),
                btn("批量格式化", this::formatRefs),
                btn("按引用重编号", this::renumberRefs));
        VBox box = new VBox(10, tools, form, refTable);
        box.setPadding(new Insets(14));
        VBox.setVgrow(refTable, Priority.ALWAYS);
        return box;
    }

    private void renderRefs() {
        fill(refTable, detail == null ? null : detail.get("references"));
    }

    private void fillRefForm(JsonNode n) {
        refType.setValue(s(n, "refType"));
        refYear.setText(s(n, "pubYear"));
        refAuthors.setText(s(n, "authors"));
        refTitle.setText(s(n, "title"));
        refSource.setText(s(n, "source"));
    }

    private ObjectNode refBody() {
        ObjectNode body = api.mapper().createObjectNode();
        body.put("refType", refType.getValue() == null ? "J" : refType.getValue());
        body.put("authors", refAuthors.getText());
        body.put("title", refTitle.getText());
        body.put("source", refSource.getText());
        try {
            body.put("pubYear", Integer.parseInt(refYear.getText().trim()));
        } catch (Exception e) {
            body.put("pubYear", 0);
        }
        body.put("isForeign", 0);
        return body;
    }

    private void addRef() {
        ObjectNode body = refBody();
        call("新增文献", () -> api.post("/api/topics/" + topicId + "/references", body), r -> {
            reloadDetail();
            clearRefForm();
        });
    }

    private void updateRef() {
        JsonNode sel = refTable.getSelectionModel().getSelectedItem();
        if (sel == null) {
            warn("请先选中一条文献");
            return;
        }
        ObjectNode body = refBody();
        call("保存文献", () -> api.put("/api/references/" + sel.path("refId").asLong(), body),
                r -> reloadDetail());
    }

    private void deleteRef() {
        JsonNode sel = refTable.getSelectionModel().getSelectedItem();
        if (sel == null || !confirm("删除这条文献？")) {
            return;
        }
        call("删除文献", () -> api.delete("/api/references/" + sel.path("refId").asLong()),
                r -> reloadDetail());
    }

    private void formatRefs() {
        call("格式化文献", () -> api.post("/api/topics/" + topicId + "/references/format", null),
                r -> {
                    info("已格式化 " + i(r, "count") + " 条文献");
                    reloadDetail();
                });
    }

    private void renumberRefs() {
        call("重编号", () -> api.post("/api/topics/" + topicId + "/references/renumber", null),
                r -> {
                    info("已重编号 " + i(r, "count") + " 条文献");
                    reloadDetail();
                });
    }

    private void clearRefForm() {
        refAuthors.clear();
        refTitle.clear();
        refSource.clear();
        refYear.clear();
    }

    // ---------------- 查重 ----------------

    private VBox dupTab() {
        dupTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        dupTable.setFixedCellSize(34);
        dupTable.setPlaceholder(new Label("尚未查重"));
        dupTable.getColumns().add(col("段落", n -> s(n, "sectionNo") + " " + s(n, "heading"), 240));
        dupTable.getColumns().add(col("匹配来源", n -> s(n, "matchedTopic"), 280));
        dupTable.getColumns().add(col("语义",n -> semanticLabel(n),90));
        dupTable.getColumns().add(col("风险", n -> i(n, "riskLevel") == 1 ? "高" : "中", 60));
        dupTable.setRowFactory(v -> new TableRow<>() {
            @Override
            protected void updateItem(JsonNode n, boolean empty) {
                super.updateItem(n, empty);
                getStyleClass().removeAll("risk-high", "risk-mid");
                if (!empty && n != null) {
                    getStyleClass().add(i(n, "riskLevel") == 1 ? "risk-high" : "risk-mid");
                }
            }
        });
        dupTable.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> {
            if (nv != null) {
                renderDupDetail(nv);
            }
        });
        dupDetail.setEditable(false);
        dupDetail.setWrapText(true);
        dupSummary.getStyleClass().add("hint");
        dupSummary.setWrapText(true);

        SplitPane split = new SplitPane(dupTable, dupDetail);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.55);

        HBox tools = new HBox(8, btn("开始查重", this::runDup), dupSummary);
        tools.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, tools, split);
        box.setPadding(new Insets(14));
        VBox.setVgrow(split, Priority.ALWAYS);
        return box;
    }

    private void runDup() {
        if (topicId == 0) {
            return;
        }
        if (!saveIfDirty()) return;
        call("查重自查", () -> api.post("/api/topics/" + topicId + "/dup-check", null), r -> {
            renderDup(r);
            reloadDetail();
        });
    }

    private void renderDup(JsonNode report) {
        if (report == null || report.isNull()) {
            dupSummary.setText("尚未查重");
            dupTable.setItems(FXCollections.observableArrayList());
            dupDetail.setText("点击「开始查重」执行检测。");
            return;
        }
        dupSummary.setText(String.format("文字重复率 %.2f%% · 命中 %d 对 · 重合字数 %d · 耗时 %.1f 秒 · %s",
                d(report, "dupRate") * 100, i(report, "hitCount"), i(report, "dupWords"),
                d(report, "costMs") / 1000.0,
                s(report,"modeNote")));
        fill(dupTable, report.get("hits"));
        if (!dupTable.getItems().isEmpty()) {
            dupTable.getSelectionModel().select(0);
        } else {
            dupDetail.setText("未发现逐字相同或语义相近的片段。");
        }
    }

    private String semanticLabel(JsonNode hit) {
        return hit.path("evidence").path("vectorAvailable").asBoolean(true)
                ? String.format("%.1f%%",d(hit,"similarity")*100):"缺向量";
    }

    private void renderDupDetail(JsonNode hit) {
        StringBuilder sb = new StringBuilder();
        JsonNode ev=hit.path("evidence");
        sb.append(i(hit,"riskLevel")==1?"优先复核":"建议复核").append("   语义相似度 ").append(semanticLabel(hit)).append('\n');
        if(ev.isObject()){
            sb.append(s(ev,"reason")).append('\n').append("引用核对：").append(s(ev,"citation")).append('\n');
            sb.append("BM25 ").append(d(ev,"bm25")).append("   匹配词：").append(s(ev,"terms")).append('\n');
            sb.append("检索名次　关键词 ").append(i(ev,"keywordRank")==0?"—":i(ev,"keywordRank"))
                    .append("　向量 ").append(i(ev,"vectorRank")==0?"—":i(ev,"vectorRank")).append('\n');
            sb.append("本对重合 ").append(i(ev,"words")).append(" 字；不同来源的重叠区间只计一次。").append('\n');
        }
        if(ev.path("spans").size()>0) {
            sb.append("\n【本段重合位置】汉字按字、英文和数字按词计，忽略标点。\n");
            for(var span:ev.path("spans")){
                int a=i(span,"first"),b=i(span,"last");
                sb.append("第 ").append(a).append("–").append(b).append(" 位　")
                  .append(b-a+1).append(" 字　").append(s(span,"excerpt")).append('\n');
            }
            sb.append('\n');
        } else sb.append("文字摘录：").append(s(hit,"snippet").isBlank()?"无连续 10 字重合":s(hit,"snippet")).append("\n\n");
        sb.append("【本篇】").append(s(hit, "sectionNo")).append(' ').append(s(hit, "heading")).append('\n');
        sb.append(s(hit, "sectionText")).append("\n\n");
        if(!s(hit,"matchedSectionText").isBlank()) sb.append("【他人】").append(s(hit, "matchedTopic")).append(" · ")
                .append(s(hit, "matchedSectionNo")).append(' ').append(s(hit, "matchedHeading")).append('\n');
        sb.append(s(hit,"matchedSectionText").isBlank()?"来源正文仅供教师复核。":s(hit,"matchedSectionText"));
        dupDetail.setText(sb.toString());
    }

    // ---------------- 检查 ----------------

    private VBox checkTab() {
        HBox tools = new HBox(6,
                btn("引用校验", this::runCitation),
                btn("格式检查", this::runFormat),
                btn("结构自检", this::runStructure));
        checkOutput.setEditable(false);
        checkOutput.setWrapText(true);
        checkOutput.setPromptText("选择上方检查项，结果会显示在这里。");
        VBox box = new VBox(10, tools, checkOutput);
        box.setPadding(new Insets(14));
        VBox.setVgrow(checkOutput, Priority.ALWAYS);
        return box;
    }

    private void runCitation() {
        call("引用校验", () -> api.post("/api/topics/" + topicId + "/citation-check", null), r -> {
            StringBuilder sb = new StringBuilder();
            sb.append("标注 ").append(i(r, "markerCount")).append(" 处，有效 ")
                    .append(i(r, "validCount")).append("，存疑 ").append(i(r, "suspectCount"))
                    .append("，无效 ").append(i(r, "invalidCount")).append("，未被引用文献 ")
                    .append(i(r, "uncitedCount")).append("\n\n");
            JsonNode arr = r.get("citations");
            if (arr != null) {
                for (JsonNode c : arr) {
                    if (!s(c, "issue").isBlank()) {
                        sb.append("[").append(s(c, "sectionNo")).append("] 文献 ")
                                .append(i(c, "refNo")).append("：").append(s(c, "issue")).append('\n');
                    }
                }
            }
            checkOutput.setText(sb.toString());
            tabs.getSelectionModel().select(5);
        });
    }

    private void runFormat() {
        call("格式检查", () -> api.post("/api/topics/" + topicId + "/format-check", null), r -> {
            checkOutput.setText(issueText("格式检查", r));
            tabs.getSelectionModel().select(5);
        });
    }

    private void runStructure() {
        call("结构自检", () -> api.get("/api/topics/" + topicId + "/structure"), r -> {
            checkOutput.setText(issueText("结构自检", r));
            tabs.getSelectionModel().select(5);
        });
    }

    private String issueText(String title, JsonNode r) {
        StringBuilder sb = new StringBuilder(title).append("：共 ").append(i(r, "count")).append(" 项\n\n");
        JsonNode arr = r.get("issues");
        if (arr != null) {
            for (JsonNode issue : arr) {
                sb.append("· ").append(s(issue, "message")).append('\n');
            }
        }
        return sb.toString();
    }

    // ---------------- 版本 ----------------

    private VBox versionTab() {
        versionTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        versionTable.setFixedCellSize(32);
        versionTable.setPlaceholder(new Label("还没有版本快照"));
        versionTable.getColumns().add(col("版本", n -> "v" + i(n, "versionNo"), 70));
        versionTable.getColumns().add(col("字数", n -> String.valueOf(i(n, "wordCount")), 80));
        versionTable.getColumns().add(col("章节", n -> String.valueOf(i(n, "sectionCount")), 70));
        versionTable.getColumns().add(col("文献", n -> String.valueOf(i(n, "refCount")), 70));
        versionTable.getColumns().add(col("时间", n -> s(n, "createdAt"), 160));
        versionTable.getColumns().add(col("说明", n -> s(n, "changeSummary"), 260));

        HBox tools = new HBox(6,
                btn("保存快照", this::saveVersion),
                btn("对比上一版", this::diffVersion),
                btn("回滚", this::rollbackVersion));
        diffArea.setEditable(false);
        diffArea.setWrapText(true);
        SplitPane split = new SplitPane(versionTable, diffArea);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.5);
        VBox box = new VBox(10, tools, split);
        box.setPadding(new Insets(14));
        VBox.setVgrow(split, Priority.ALWAYS);
        return box;
    }

    private void renderVersions() {
        fill(versionTable, detail == null ? null : detail.get("versions"));
    }

    private void saveVersion() {
        String summary = input("保存版本快照", "版本说明", "桌面端保存");
        if (summary == null) {
            return;
        }
        call("保存版本", () -> api.post("/api/topics/" + topicId + "/version",
                Map.of("summary", summary)), r -> {
            info("已保存 v" + i(r, "versionNo"));
            reloadDetail();
        });
    }

    private void diffVersion() {
        JsonNode sel = versionTable.getSelectionModel().getSelectedItem();
        if (sel == null) {
            warn("请先选中一个版本");
            return;
        }
        int no = i(sel, "versionNo");
        int from = Math.max(0, no - 1);
        call("版本对比", () -> api.get("/api/topics/" + topicId + "/versions/" + no + "/diff?from=" + from),
                r -> {
                    StringBuilder sb = new StringBuilder();
                    sb.append("对比 v").append(i(r, "fromVersion")).append(" → v")
                            .append(i(r, "toVersion")).append("：新增 ")
                            .append(i(r, "addedSections")).append("，删除 ")
                            .append(i(r, "removedSections")).append("，修改 ")
                            .append(i(r, "changedSections")).append("\n\n");
                    JsonNode arr = r.get("sections");
                    if (arr != null) {
                        for (JsonNode sec : arr) {
                            sb.append("【").append(s(sec, "sectionNo")).append(' ')
                                    .append(s(sec, "heading")).append("】")
                                    .append(s(sec, "changeType")).append('\n');
                            JsonNode lines = sec.get("lines");
                            if (lines != null) {
                                for (JsonNode line : lines) {
                                    sb.append("  ").append(s(line, "op")).append(' ')
                                            .append(s(line, "text")).append('\n');
                                }
                            }
                            sb.append('\n');
                        }
                    }
                    diffArea.setText(sb.toString());
                });
    }

    private void rollbackVersion() {
        JsonNode sel = versionTable.getSelectionModel().getSelectedItem();
        if (sel == null || !confirm("回滚到 v" + i(sel, "versionNo") + "？当前内容会先保存为新版本。")) {
            return;
        }
        int no = i(sel, "versionNo");
        call("回滚版本", () -> api.post("/api/topics/" + topicId + "/versions/" + no + "/rollback", null),
                r -> {
                    info("已回滚，恢复 " + i(r, "restored") + " 个章节，生成新版本 v"
                            + i(r, "createdVersion"));
                    reloadDetail();
                });
    }

    // ---------------- 协作 ----------------

    private VBox collabTab() {
        Tab owners = new Tab("章节负责人", buildOwnersPane());
        Tab comments = new Tab("评论批注", buildCommentsPane());
        Tab feedback = new Tab("导师反馈", buildFeedbackPane());
        owners.setClosable(false);
        comments.setClosable(false);
        feedback.setClosable(false);
        TabPane pane = new TabPane(owners, comments, feedback);
        pane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox box = new VBox(pane);
        box.setPadding(new Insets(10));
        VBox.setVgrow(pane, Priority.ALWAYS);
        return box;
    }

    private VBox buildOwnersPane() {
        ownerTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        ownerTable.setFixedCellSize(34);
        ownerTable.setPlaceholder(new Label("同步章节后可分配负责人"));
        ownerTable.getColumns().add(col("章节", n -> s(n, "sectionNo") + " " + s(n, "heading"), 320));
        ownerTable.getColumns().add(col("负责人", n -> s(n, "ownerName").isBlank()
                ? "未设置" : s(n, "ownerName"), 180));
        ownerTable.getColumns().add(col("字数", n -> String.valueOf(i(n, "wordCount")), 80));
        ownerBox.setCellFactory(v -> userCell());
        ownerBox.setButtonCell(userCell());
        ownerTable.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> {
            if (nv == null) {
                return;
            }
            long ownerId = nv.path("ownerId").asLong();
            for (JsonNode u : users) {
                if (u.path("userId").asLong() == ownerId) {
                    ownerBox.getSelectionModel().select(u);
                    return;
                }
            }
            ownerBox.getSelectionModel().clearSelection();
        });
        HBox tools = new HBox(6,
                btn("按学号分配", this::assignNumber),
                btn("清除负责人", () -> setOwner(true)),
                btn("刷新", this::renderOwners));
        VBox box = new VBox(10, tools, ownerTable, hint("选中章节后指定负责人，负责人可编辑该章节"));
        box.setPadding(new Insets(12));
        VBox.setVgrow(ownerTable, Priority.ALWAYS);
        return box;
    }

    private void renderOwners() {
        fill(ownerTable, detail == null ? null : detail.get("sections"));
    }

    private void assignNumber(){
        var section=ownerTable.getSelectionModel().getSelectedItem();
        if(section==null){warn("请先选中章节");return;}
        String number=input("按学号分配章节","学生学号（演示账号 demo02）");
        if(number==null || number.isBlank())return;
        call("分配章节",()->api.put("/api/sections/"+section.path("sectionId").asLong()+"/assign",
                Map.of("studentNo",number.strip())),r->reloadDetail());
    }

    private void assignedEditor(){
        call("读取分工",()->api.get("/api/assigned"),rows->{
            if(rows.isEmpty()){warn("暂无其他同学分配的章节");return;}
            var names=new ArrayList<String>();
            for(var row:rows) names.add("#"+row.path("sectionId").asLong()+"　"+s(row,"heading"));
            var picker=new ChoiceDialog<String>(names.getFirst(),names);
            picker.setTitle("分配给我的章节");picker.setHeaderText("仅列出当前获准编辑的章节");
            String choice=picker.showAndWait().orElse(null);
            if(choice==null)return;
            var row=rows.get(names.indexOf(choice));
            String path="/api/assigned/"+row.path("sectionId").asLong();
            var dialog=new Dialog<ButtonType>();
            dialog.setTitle(choice);
            var text=new TextArea(s(row,"content"));
            text.setWrapText(true);
            var note=new TextField();
            note.setPromptText("给选题负责人的评论");
            var status=new Label("保存后会自动生成版本。请在关闭前保存。");
            status.setWrapText(true);
            var save=new Button("保存正文");
            var send=new Button("发送评论");
            long[] rev={row.path("revision").asLong()};
            save.setOnAction(e->{
                String snapshot=text.getText();
                var body=Map.of("content",snapshot,"revision",String.valueOf(rev[0]));
                call("保存协作章节",()->api.put(path,body),v->{
                    rev[0]=v.path("revision").asLong();
                    status.setText("已保存修订 "+rev[0]+(snapshot.equals(text.getText())?"":"，仍有未保存的编辑"));
                });
            });
            send.setOnAction(e->{
                String comment=note.getText();
                if(comment.isBlank())return;
                call("评论",()->api.post(path+"/comments",Map.of("content",comment)),v->{
                    note.clear();status.setText("评论已提交");
                });
            });
            dialog.getDialogPane().setContent(new VBox(10,text,note,new HBox(8,save,send),status));
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            dialog.showAndWait();
        });
    }

    private void setOwner(boolean clear) {
        JsonNode sec = ownerTable.getSelectionModel().getSelectedItem();
        if (sec == null) {
            warn("请先选中一个章节");
            return;
        }
        long sid = sec.path("sectionId").asLong();
        ObjectNode body = api.mapper().createObjectNode();
        if (clear || ownerBox.getValue() == null) {
            body.putNull("ownerId");
        } else {
            body.put("ownerId", ownerBox.getValue().path("userId").asLong());
        }
        call("设置负责人", () -> api.put("/api/sections/" + sid + "/owner", body),
                r -> reloadDetail());
    }

    private VBox buildCommentsPane() {
        commentTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        commentTable.setFixedCellSize(34);
        commentTable.setPlaceholder(new Label("还没有评论"));
        commentTable.getColumns().add(col("章节", n -> s(n, "sectionNo") + " " + s(n, "heading"), 220));
        commentTable.getColumns().add(col("用户", n -> s(n, "user"), 100));
        commentTable.getColumns().add(col("评论", n -> s(n, "content"), 380));
        commentTable.getColumns().add(col("状态", n -> i(n, "resolved") == 1 ? "已解决" : "待处理", 80));
        commentTable.setRowFactory(v -> {
            TableRow<JsonNode> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && row.getItem() != null) {
                    toggleComment(row.getItem());
                }
            });
            return row;
        });
        HBox tools = new HBox(6,
                btn("新增评论", this::addComment),
                btn("标记解决/重开", this::toggleSelectedComment),
                btn("删除", this::deleteComment),
                btn("刷新", this::loadComments));
        VBox box = new VBox(10, tools, commentTable, hint("双击评论可切换解决状态"));
        box.setPadding(new Insets(12));
        VBox.setVgrow(commentTable, Priority.ALWAYS);
        return box;
    }

    private void loadComments() {
        if (topicId == 0) {
            return;
        }
        call("加载评论", () -> api.get("/api/topics/" + topicId + "/comments"),
                r -> fill(commentTable, r));
    }

    private void addComment() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("新增评论");
        ComboBox<JsonNode> section = new ComboBox<>(sectionBox.getItems());
        section.setCellFactory(v -> sectionCell());
        section.setButtonCell(sectionCell());
        if (!sectionBox.getItems().isEmpty()) {
            section.getSelectionModel().select(0);
        }
        ComboBox<JsonNode> user = new ComboBox<>();
        user.getItems().addAll(users);
        user.setCellFactory(v -> userCell());
        user.setButtonCell(userCell());
        JsonNode student = null;
        for (JsonNode u : users) {
            if (i(u, "role") == 1) {
                student = u;
                break;
            }
        }
        if (student != null) {
            user.getSelectionModel().select(student);
        }
        TextArea content = new TextArea();
        content.setPrefRowCount(3);
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(12));
        grid.addRow(0, new Label("章节"), section);
        grid.addRow(1, new Label("用户"), user);
        grid.addRow(2, new Label("内容"), content);
        GridPane.setHgrow(section, Priority.ALWAYS);
        GridPane.setHgrow(user, Priority.ALWAYS);
        GridPane.setHgrow(content, Priority.ALWAYS);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }
        if (section.getValue() == null || user.getValue() == null) {
            warn("章节和用户不能为空");
            return;
        }
        ObjectNode body = api.mapper().createObjectNode();
        body.put("sectionId", section.getValue().path("sectionId").asLong());
        body.put("userId", user.getValue().path("userId").asLong());
        body.put("content", content.getText());
        call("新增评论", () -> api.post("/api/topics/" + topicId + "/comments", body),
                r -> loadComments());
    }

    private void toggleSelectedComment() {
        JsonNode c = commentTable.getSelectionModel().getSelectedItem();
        if (c == null) {
            warn("请先选中一条评论");
            return;
        }
        toggleComment(c);
    }

    private void toggleComment(JsonNode c) {
        int next = i(c, "resolved") == 1 ? 0 : 1;
        call("更新评论", () -> api.post("/api/comments/" + c.path("commentId").asLong()
                + "/resolve", Map.of("resolved", next)), r -> loadComments());
    }

    private void deleteComment() {
        JsonNode c = commentTable.getSelectionModel().getSelectedItem();
        if (c == null || !confirm("删除这条评论？")) {
            return;
        }
        call("删除评论", () -> api.delete("/api/comments/" + c.path("commentId").asLong()),
                r -> loadComments());
    }

    private ListCell<JsonNode> userCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(JsonNode n, boolean empty) {
                super.updateItem(n, empty);
                setText(empty || n == null ? "" : s(n, "name") + "（" + s(n, "studentNo") + "）");
            }
        };
    }

    private VBox buildFeedbackPane() {
        feedbackTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        feedbackTable.setFixedCellSize(34);
        feedbackTable.setPlaceholder(new Label("还没有导师反馈"));
        feedbackTable.getColumns().add(col("章节", n -> s(n, "sectionNo") + " " + s(n, "heading"), 200));
        feedbackTable.getColumns().add(col("教师", n -> s(n, "teacher"), 100));
        feedbackTable.getColumns().add(col("意见", n -> s(n, "content"), 420));
        feedbackTable.getColumns().add(col("状态", n -> i(n, "status") == 1 ? "已处理" : "待处理", 80));
        feedbackTable.setRowFactory(v -> {
            TableRow<JsonNode> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && row.getItem() != null) {
                    JsonNode f = row.getItem();
                    int next = i(f, "status") == 1 ? 0 : 1;
                    call("更新反馈", () -> api.post("/api/feedback/" + f.path("feedbackId").asLong()
                            + "/status", Map.of("status", next)), r -> loadFeedback());
                }
            });
            return row;
        });
        HBox tools = new HBox(6, btn("新增反馈", this::addFeedback), btn("刷新", this::loadFeedback));
        VBox box = new VBox(10, tools, feedbackTable, hint("双击反馈可切换处理状态"));
        box.setPadding(new Insets(12));
        VBox.setVgrow(feedbackTable, Priority.ALWAYS);
        return box;
    }

    private void loadFeedback() {
        if (topicId == 0) {
            return;
        }
        call("加载反馈", () -> api.get("/api/topics/" + topicId + "/feedback"),
                r -> fill(feedbackTable, r));
    }

    private void addFeedback() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("新增导师反馈");
        ComboBox<JsonNode> section = new ComboBox<>(sectionBox.getItems());
        section.setCellFactory(v -> sectionCell());
        section.setButtonCell(sectionCell());
        if (!sectionBox.getItems().isEmpty()) {
            section.getSelectionModel().select(0);
        }
        TextArea content = new TextArea();
        content.setPrefRowCount(4);
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(12));
        grid.addRow(0, new Label("章节"), section);
        grid.addRow(1, new Label("意见"), content);
        GridPane.setHgrow(section, Priority.ALWAYS);
        GridPane.setHgrow(content, Priority.ALWAYS);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }
        ObjectNode body = api.mapper().createObjectNode();
        if (section.getValue() != null) {
            body.put("sectionId", section.getValue().path("sectionId").asLong());
        }
        JsonNode teacher = teacherUser();
        if (teacher != null) {
            body.put("teacherId", teacher.path("userId").asLong());
        }
        body.put("content", content.getText());
        body.put("severity", 1);
        call("新增反馈", () -> api.post("/api/topics/" + topicId + "/feedback", body), r -> loadFeedback());
    }

    private JsonNode teacherUser() {
        for (JsonNode u : users) {
            if (i(u, "role") == 2) {
                return u;
            }
        }
        return users.isEmpty() ? null : users.get(0);
    }

    // ---------------- AI ----------------

    private VBox aiTab() {
        aiSectionBox.setCellFactory(v -> sectionCell());
        aiSectionBox.setButtonCell(sectionCell());
        HBox row1 = new HBox(8,
                btn("结构诊断", this::runAiStructure),
                btn("润色选中章节", this::runAiPolish),
                btn("题录初筛", this::runAiCitation),btn("原文核验", this::checkSource));
        row1.setAlignment(Pos.CENTER_LEFT);
        HBox row2 = new HBox(8, new Label("润色或核验章节"), aiSectionBox);
        row2.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(aiSectionBox, Priority.ALWAYS);
        aiOutput.setEditable(false);
        aiOutput.setWrapText(true);
        Label tip = hint("默认离线演示。云模式会将选中内容发至百炼，请仅使用已授权的论文和文献。");
        VBox box = new VBox(10, row1, row2, tip, aiOutput);
        box.setPadding(new Insets(14));
        VBox.setVgrow(aiOutput, Priority.ALWAYS);
        return box;
    }

    private void runAiStructure() {
        call("结构诊断", () -> api.post("/api/topics/" + topicId + "/ai-structure", null), r -> {
            StringBuilder sb = new StringBuilder();
            sb.append("综合评分：").append(i(r, "score")).append("\n");
            sb.append("模型：").append(s(r, "model")).append("（")
                    .append(d(r, "costMs") / 1000.0).append(" 秒）\n\n");
            appendList(sb, "缺失环节", r.get("missing"));
            appendList(sb, "逻辑问题", r.get("logic"));
            appendList(sb, "修改建议", r.get("suggestions"));
            aiOutput.setText(sb.toString());
            tabs.getSelectionModel().select(8);
        });
    }

    private void runAiPolish() {
        JsonNode sec = aiSectionBox.getValue();
        if (sec == null) {
            warn("请先选择要润色的章节");
            return;
        }
        long id = sec.path("sectionId").asLong();
        call("智能润色", () -> api.post("/api/sections/" + id + "/ai-polish", null), r -> {
            StringBuilder sb = new StringBuilder();
            sb.append("章节：").append(s(r, "sectionNo")).append(' ').append(s(r, "heading"))
                    .append("\n模型：").append(s(r, "model")).append("（")
                    .append(d(r, "costMs") / 1000.0).append(" 秒）\n\n");
            JsonNode items = r.get("items");
            if (items != null) {
                int idx = 1;
                for (JsonNode it : items) {
                    sb.append(idx++).append(". 原文：").append(s(it, "original")).append('\n');
                    sb.append("   改写：").append(s(it, "rewritten")).append('\n');
                    sb.append("   理由：").append(s(it, "reason")).append("\n\n");
                }
            }
            aiOutput.setText(sb.toString());
            tabs.getSelectionModel().select(8);
        });
    }

    private void checkSource() {
        var sec=aiSectionBox.getValue();
        if(sec==null){warn("请先选择包含引用标记的章节");return;}
        var dialog=new Dialog<ButtonType>();
        dialog.setTitle("核对引用与文献原文");
        var ref=new TextField("1");var nth=new TextField("1");
        var location=new TextField();
        location.setPromptText("原文页码或定位信息");
        var source=new TextArea();
        source.setWrapText(true);
        source.setPromptText("请粘贴已获授权的原文，每段一行，最多 30000 字符");
        source.setPrefRowCount(9);
        var form=new VBox(9,new Label("文献编号"),ref,new Label("本节第几次出现"),nth,location,source,
            new Label("云模式发送引用句、题名与至多三个候选段。请人工复查证据。"));
        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK,ButtonType.CANCEL);
        if(dialog.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK)return;
        var body=api.mapper().createObjectNode().put("sectionId",sec.path("sectionId").asLong())
                .put("locator",location.getText()).put("source",source.getText());
        try{body.put("refNo",Integer.parseInt(ref.getText().trim())).put("occurrence",Integer.parseInt(nth.getText().trim()));}
        catch(NumberFormatException e){warn("编号与次序须为整数");return;}
        long selected=topicId;
        call("原文核验",()->api.post("/api/topics/"+selected+"/ai-source",body),r->{
            if(selected!=topicId)return;
            aiOutput.setText(s(r,"verdict")+"　"+s(r,"model")+"\\n\\n引用句　"+s(r,"claim")+
              "\\n原文位置　"+s(r,"locator")+"\\n逐字摘录　"+s(r,"quote")+"\\n理由　"+s(r,"reason")+
              "\\n\\n命中段落\\n"+s(r,"passage"));
        });
    }

    private void runAiCitation() {
        call("引用智能复核", () -> api.post("/api/topics/" + topicId
                + "/ai-citation?low=0.30&high=0.60", null), r -> {
            StringBuilder sb = new StringBuilder();
            sb.append("复核 ").append(i(r, "checked")).append(" 条，模型 ")
                    .append(s(r, "model")).append("（").append(d(r, "costMs") / 1000.0)
                    .append(" 秒）\n\n");
            JsonNode items = r.get("items");
            if (items != null) {
                for (JsonNode it : items) {
                    sb.append("[").append(s(it, "sectionNo")).append("] 文献 ")
                            .append(i(it, "refNo")).append("：").append(s(it, "verdict"))
                            .append(" — ").append(s(it, "reason")).append('\n');
                }
            }
            aiOutput.setText(sb.toString());
            tabs.getSelectionModel().select(8);
        });
    }

    private void appendList(StringBuilder sb, String title, JsonNode arr) {
        sb.append(title).append("：\n");
        if (arr == null || !arr.isArray() || arr.isEmpty()) {
            sb.append("  （无）\n\n");
            return;
        }
        for (JsonNode n : arr) {
            sb.append("  · ").append(n.asText()).append('\n');
        }
        sb.append('\n');
    }

    // ---------------- 导出 ----------------

    private VBox exportTab() {
        Label tip = hint("导出会读取后端生成的成稿，桌面端负责保存到本地。");
        HBox row = new HBox(8,
                btn("导出 Word", () -> exportFile("docx")),
                btn("导出 PDF", () -> exportFile("pdf")),
                btn("导出 Markdown", () -> exportFile("md")));
        VBox box = new VBox(12, tip, row);
        box.setPadding(new Insets(14));
        return box;
    }

    private void exportFile(String type) {
        if (topicId == 0) {
            return;
        }
        String path = "/api/topics/" + topicId + "/export";
        String ext = type;
        if ("docx".equals(type) || "pdf".equals(type)) {
            path = path + "." + type;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("保存导出文件");
        chooser.setInitialFileName("课程报告_" + topicId + "." + ext);
        File file = chooser.showSaveDialog(stage);
        if (file == null) {
            return;
        }
        String finalPath = path;
        call("导出文件", () -> {
            byte[] data = api.bytes(finalPath);
            try {
                Files.write(file.toPath(), data);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            return api.mapper().createObjectNode().put("size", data.length);
        }, r -> info("已导出：" + file.getAbsolutePath()));
    }

    // ---------------- 数据加载 ----------------

    private void loadUsers() {
        call("加载用户", () -> api.get("/api/users"), r -> {
            users = new ArrayList<>();
            if (r != null && r.isArray()) {
                r.forEach(users::add);
            }
            ownerBox.getItems().setAll(users);
        });
    }

    private void loadTopics() {
        call("加载报告", () -> api.get("/api/topics"), r -> {
            allTopics.clear();
            if (r != null && r.isArray()) {
                r.forEach(allTopics::add);
            }
            applyTopicFilter();
            if (topicCount != null) {
                topicCount.setText(allTopics.size() + " 篇");
            }
            if (!topicList.getItems().isEmpty()) {
                topicList.getSelectionModel().select(0);
            } else {
                status.setText("还没有报告，请先新建");
            }
        });
    }

    private void applyTopicFilter() {
        String q = topicFilter.getText() == null ? "" : topicFilter.getText().trim().toLowerCase();
        ObservableList<JsonNode> list = FXCollections.observableArrayList();
        for (JsonNode n : allTopics) {
            if (q.isEmpty()
                    || s(n, "title").toLowerCase().contains(q)
                    || s(n, "student").toLowerCase().contains(q)) {
                list.add(n);
            }
        }
        topicList.setItems(list);
    }

    private void loadTopic(long id) {
        topicId = id;
        call("加载报告详情", () -> api.get("/api/topics/" + id), d -> {
            detail = d;
            renderOverview();
            reloadOutline();
            fillSections();
            renderRefs();
            renderDup(d.get("latestCheck"));
            renderVersions();
            renderOwners();
            loadComments();
            loadFeedback();
            status.setText("已加载：" + s(d, "title"));
        });
    }

    private void reloadDetail() {
        if (topicId == 0) {
            return;
        }
        call("刷新详情", () -> api.get("/api/topics/" + topicId), d -> {
            detail = d;
            renderOverview();
            renderRefs();
            renderVersions();
            fillSections();
            renderOwners();
            refreshTopicCard();
        });
    }

    private void reloadOutline() {
        if (topicId == 0) {
            return;
        }
        call("加载提纲", () -> api.get("/api/topics/" + topicId + "/outline"), r -> {
            outlineArray = r;
            renderOutline();
        });
    }

    private void refreshTopicCard() {
        JsonNode selected = topicList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        long id = selected.path("topicId").asLong();
        call("刷新列表", () -> api.get("/api/topics"), r -> {
            ObservableList<JsonNode> list = FXCollections.observableArrayList();
            r.forEach(list::add);
            topicList.setItems(list);
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).path("topicId").asLong() == id) {
                    topicList.getSelectionModel().select(i);
                    break;
                }
            }
        });
    }

    private void reloadAll() {
        loadUsers();
        loadTopics();
        if (topicId != 0) {
            loadTopic(topicId);
        }
    }

    // ---------------- 选题增删改 ----------------

    private void createTopic() {
        JsonNode form = topicDialog(null);
        if (form == null) {
            return;
        }
        call("新建报告", () -> api.post("/api/topics", form), r -> {
            info("已创建报告");
            loadTopics();
        });
    }

    private void editTopic() {
        JsonNode sel = topicList.getSelectionModel().getSelectedItem();
        if (sel == null) {
            return;
        }
        JsonNode detailNow = detail;
        JsonNode form = topicDialog(detailNow);
        if (form == null) {
            return;
        }
        long id = sel.path("topicId").asLong();
        call("保存报告", () -> api.put("/api/topics/" + id, form), r -> {
            info("已保存");
            loadTopics();
            loadTopic(id);
        });
    }

    private void deleteTopic() {
        JsonNode sel = topicList.getSelectionModel().getSelectedItem();
        if (sel == null || !confirm("删除这篇报告及其全部章节、文献、版本？")) {
            return;
        }
        long id = sel.path("topicId").asLong();
        call("删除报告", () -> api.delete("/api/topics/" + id), r -> {
            info("已删除");
            detail = null;
            topicId = 0;
            loadTopics();
        });
    }

    private JsonNode topicDialog(JsonNode existing) {
        if (users.isEmpty()) {
            try {
                JsonNode arr = api.get("/api/users");
                if (arr != null && arr.isArray()) {
                    arr.forEach(users::add);
                }
            } catch (Exception ignored) {
            }
        }
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(existing == null ? "新建报告" : "编辑报告");
        TextField title = new TextField(existing == null ? "" : s(existing, "title"));
        TextField field = new TextField(existing == null ? "" : s(existing, "field"));
        TextField advisor = new TextField(existing == null ? "" : s(existing, "advisor"));
        TextField course = new TextField(existing == null ? "" : s(existing, "courseName"));
        TextField target = new TextField(existing == null ? "6000" : s(existing, "targetWords"));
        ComboBox<JsonNode> student = new ComboBox<>();
        for (JsonNode u : users) {
            if (i(u, "role") == 1) {
                student.getItems().add(u);
            }
        }
        student.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(JsonNode n, boolean empty) {
                super.updateItem(n, empty);
                setText(empty || n == null ? "" : s(n, "name") + " " + s(n, "studentNo"));
            }
        });
        student.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(JsonNode n, boolean empty) {
                super.updateItem(n, empty);
                setText(empty || n == null ? "" : s(n, "name") + " " + s(n, "studentNo"));
            }
        });
        if (existing != null) {
            String no = s(existing, "studentNo");
            for (JsonNode u : student.getItems()) {
                if (s(u, "studentNo").equals(no)) {
                    student.getSelectionModel().select(u);
                    break;
                }
            }
        }
        if (student.getValue() == null && !student.getItems().isEmpty()) {
            student.getSelectionModel().select(0);
        }
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));
        grid.addRow(0, new Label("题目"), title);
        grid.addRow(1, new Label("学生"), student);
        grid.addRow(2, new Label("研究方向"), field);
        grid.addRow(3, new Label("课程"), course);
        grid.addRow(4, new Label("指导教师"), advisor);
        grid.addRow(5, new Label("目标字数"), target);
        GridPane.setHgrow(title, Priority.ALWAYS);
        GridPane.setHgrow(field, Priority.ALWAYS);
        GridPane.setHgrow(course, Priority.ALWAYS);
        GridPane.setHgrow(advisor, Priority.ALWAYS);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.getDialogPane().setPrefWidth(460);
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return null;
        }
        ObjectNode body = api.mapper().createObjectNode();
        if (student.getValue() != null) {
            body.put("studentId", student.getValue().path("userId").asLong());
        }
        body.put("title", title.getText());
        body.put("field", field.getText());
        body.put("courseName", course.getText());
        body.put("advisor", advisor.getText());
        try {
            body.put("targetWords", Integer.parseInt(target.getText().trim()));
        } catch (Exception e) {
            body.put("targetWords", 6000);
        }
        body.put("status", existing == null ? 0 : i(existing, "status"));
        return body;
    }

    // ---------------- 工具 ----------------

    private Button btn(String text, Runnable action) {
        Button b = new Button(text);
        b.setOnAction(e -> action.run());
        return b;
    }

    private Separator sep() {
        Separator s = new Separator(Orientation.VERTICAL);
        s.setPrefHeight(20);
        return s;
    }

    private Label hint(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("hint");
        return l;
    }

    private TableColumn<JsonNode, String> col(String title, Function<JsonNode, String> f, double width) {
        TableColumn<JsonNode, String> c = new TableColumn<>(title);
        c.setCellValueFactory(cd -> new ReadOnlyStringWrapper(f.apply(cd.getValue())));
        c.setPrefWidth(width);
        return c;
    }

    private void fill(TableView<JsonNode> table, JsonNode arr) {
        ObservableList<JsonNode> list = FXCollections.observableArrayList();
        if (arr != null && arr.isArray()) {
            arr.forEach(list::add);
        }
        table.setItems(list);
    }

    private void call(String name, Supplier<JsonNode> work, Consumer<JsonNode> ok) {
        status.setText(name + " 进行中…");
        Task<JsonNode> task = new Task<>() {
            @Override
            protected JsonNode call() {
                return work.get();
            }
        };
        task.setOnSucceeded(e -> {
            status.setText(name + " 完成");
            try {
                if (ok != null) {
                    ok.accept(task.getValue());
                }
            } catch (Exception ex) {
                fail(ex);
            }
        });
        task.setOnFailed(e -> {
            status.setText(name + " 失败");
            fail(task.getException());
        });
        Thread t = new Thread(task, name);
        t.setDaemon(true);
        t.start();
    }

    private void fail(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getMessage() == null) {
            cause = cause.getCause();
        }
        String msg = cause.getMessage() == null ? cause.toString() : cause.getMessage();
        status.setText("失败：" + msg);
        Alert alert = new Alert(Alert.AlertType.ERROR, msg, ButtonType.OK);
        alert.setHeaderText("操作失败");
        alert.showAndWait();
    }

    private void warn(String msg) {
        status.setText(msg);
        new Alert(Alert.AlertType.WARNING, msg, ButtonType.OK).showAndWait();
    }

    private void info(String msg) {
        status.setText(msg);
    }

    private boolean confirm(String msg) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, msg, ButtonType.OK, ButtonType.CANCEL);
        alert.setHeaderText(null);
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private String input(String title, String label) {
        return input(title, label, "");
    }

    private String input(String title, String label, String initial) {
        TextInputDialog dialog = new TextInputDialog(initial);
        dialog.setTitle(title);
        dialog.setHeaderText(null);
        dialog.setContentText(label);
        return dialog.showAndWait().orElse(null);
    }

    private static String statusText(int status) {
        String[] names = {"选题", "大纲", "写作", "查重", "定稿"};
        return status >= 0 && status < names.length ? names[status] : "未知";
    }

    private String dupRateText(JsonNode report) {
        if (report == null || report.isNull()) {
            return "未查重";
        }
        return String.format("%.2f%%", d(report, "dupRate") * 100);
    }

    private static String s(JsonNode n, String f) {
        JsonNode v = n == null ? null : n.get(f);
        return v == null || v.isNull() ? "" : v.asText();
    }

    private static int i(JsonNode n, String f) {
        JsonNode v = n == null ? null : n.get(f);
        return v == null || v.isNull() ? 0 : v.asInt();
    }

    private static double d(JsonNode n, String f) {
        JsonNode v = n == null ? null : n.get(f);
        return v == null || v.isNull() ? 0 : v.asDouble();
    }
}
