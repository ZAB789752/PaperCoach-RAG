package com.campus.paper.desktop;

import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.event.Event;
import javafx.scene.image.Image;
import javafx.scene.effect.DropShadow;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.scene.paint.Color;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.StrokeLineCap;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * 开屏：黑底电源键 -> 点击后无痕播放开场视频 -> 通知主窗口淡入。
 * 视频查找顺序：环境变量 PAPER_INTRO > 工作目录 intro.mp4 > 程序目录 intro.mp4 > 内置资源 intro.mp4。
 */
public class IntroScreen {

    private static final String ACCENT = "#E1251B";
    private static final String INK = "#F2F4F7";

    private final Runnable onReveal;
    private final Stage stage = new Stage();
    private final StackPane root = new StackPane();
    private final MediaView mediaView = new MediaView();
    private final StackPane switchLayer;
    private Circle ring;
    private final StackPane powerButton;

    private MediaPlayer player;
    private Label hintLabel;
    private Button skipButton;
    private boolean started;
    private boolean revealed;
    private long startedAt;

    public IntroScreen(Runnable onReveal) {
        this.onReveal = onReveal;

        root.setStyle("-fx-background-color: radial-gradient(center 50% 50%, radius 62%, "
                + "#171a20 0%, #0a0c10 60%, #030405 100%);");

        mediaView.setPreserveRatio(true);
        mediaView.setSmooth(true);
        mediaView.setOpacity(0);
        mediaView.fitWidthProperty().bind(root.widthProperty());
        mediaView.fitHeightProperty().bind(root.heightProperty());

        root.widthProperty().addListener((o, ov, nv) -> updateViewport());
        root.heightProperty().addListener((o, ov, nv) -> updateViewport());

        powerButton = buildPowerButton();
        switchLayer = buildSwitchLayer();

        skipButton = buildSkipButton();
        root.getChildren().addAll(mediaView, switchLayer, skipButton);
    }

    /** 电源键：细红环 + 中央通电符号，悬停发亮。 */
    private StackPane buildPowerButton() {
        Circle halo = new Circle(92, Color.web(ACCENT, 0.07));
        halo.setEffect(new DropShadow(72, Color.web(ACCENT, 0.34)));

        ring = new Circle(78);
        ring.setFill(Color.TRANSPARENT);
        ring.setStroke(Color.web(ACCENT, 0.9));
        ring.setStrokeWidth(2.6);

        Circle pulse = new Circle(78);
        pulse.setFill(Color.TRANSPARENT);
        pulse.setStroke(Color.web(ACCENT, 0.5));
        pulse.setStrokeWidth(1.1);
        pulse.setMouseTransparent(true);
        ScaleTransition pulseScale = new ScaleTransition(Duration.seconds(2.6), pulse);
        pulseScale.setFromX(1);
        pulseScale.setFromY(1);
        pulseScale.setToX(1.3);
        pulseScale.setToY(1.3);
        FadeTransition pulseFade = new FadeTransition(Duration.seconds(2.6), pulse);
        pulseFade.setFromValue(0.5);
        pulseFade.setToValue(0);
        ParallelTransition pulseAnim = new ParallelTransition(pulseScale, pulseFade);
        pulseAnim.setCycleCount(Animation.INDEFINITE);
        pulseAnim.play();

        Arc arc = new Arc(0, 0, 32, 32, 116, 308);
        arc.setType(ArcType.OPEN);
        arc.setFill(null);
        arc.setStroke(Color.web(INK));
        arc.setStrokeWidth(3.2);
        arc.setStrokeLineCap(StrokeLineCap.ROUND);

        Line bar = new Line(0, -34, 0, -4);
        bar.setStroke(Color.web(INK));
        bar.setStrokeWidth(3.2);
        bar.setStrokeLineCap(StrokeLineCap.ROUND);

        StackPane glyph = new StackPane(new Group(arc, bar));
        glyph.setMouseTransparent(true);

        StackPane button = new StackPane(halo, pulse, ring, glyph);
        button.setPrefSize(196, 196);
        button.setMinSize(196, 196);
        button.setMaxSize(196, 196);
        button.setCursor(Cursor.HAND);

        button.setOnMouseEntered(e -> {
            scale(button, 1.05, 150);
            ring.setStroke(Color.web(ACCENT));
            ring.setStrokeWidth(3.6);
        });
        button.setOnMouseExited(e -> {
            scale(button, 1.0, 180);
            ring.setStroke(Color.web(ACCENT, 0.9));
            ring.setStrokeWidth(2.6);
        });
        button.setOnMouseClicked(e -> {
            e.consume();
            start();
        });
        return button;
    }

    private void scale(StackPane node, double value, double millis) {
        ScaleTransition s = new ScaleTransition(Duration.millis(millis), node);
        s.setToX(value);
        s.setToY(value);
        s.setInterpolator(Interpolator.EASE_OUT);
        s.play();
    }

    private StackPane buildSwitchLayer() {
        Label name = new Label("课程论文写作协作系统");
        name.setStyle("-fx-text-fill:#EEF2F7; -fx-font-size:21px; -fx-font-weight:bold;");
        hintLabel = new Label("点击电源键启动");
        hintLabel.setStyle("-fx-text-fill:#8A93A0; -fx-font-size:12.5px;");

        VBox textBox = new VBox(10, name, hintLabel);
        textBox.setAlignment(Pos.CENTER);

        VBox center = new VBox(26, powerButton, textBox);
        center.setAlignment(Pos.CENTER);
        center.setMouseTransparent(true);

        Label left = new Label("PAPER COACH · v1.0");
        left.setStyle("-fx-text-fill:#59616E; -fx-font-size:11px;");
        Label right = new Label("JavaFX 21 · openGauss · DeepSeek");
        right.setStyle("-fx-text-fill:#59616E; -fx-font-size:11px;");
        HBox bottom = new HBox(left, new Region(), right);
        HBox.setHgrow(bottom.getChildren().get(1), Priority.ALWAYS);
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.setPadding(new Insets(0, 34, 26, 34));
        bottom.setMaxWidth(Double.MAX_VALUE);
        bottom.setMouseTransparent(true);

        Button quit = new Button("\u2715  退出");
        quit.setFocusTraversable(false);
        quit.setStyle("-fx-background-color: rgba(255,255,255,0.07); -fx-text-fill: #A7B0BE;"
                + " -fx-font-size: 12.5px; -fx-cursor: hand; -fx-background-radius: 16;"
                + " -fx-padding: 6 14 6 14;");
        quit.setOnMouseEntered(e -> quit.setStyle("-fx-background-color: rgba(255,255,255,0.16);"
                + " -fx-text-fill: #FFFFFF; -fx-font-size: 12.5px; -fx-cursor: hand;"
                + " -fx-background-radius: 16; -fx-padding: 6 14 6 14;"));
        quit.setOnMouseExited(e -> quit.setStyle("-fx-background-color: rgba(255,255,255,0.07);"
                + " -fx-text-fill: #A7B0BE; -fx-font-size: 12.5px; -fx-cursor: hand;"
                + " -fx-background-radius: 16; -fx-padding: 6 14 6 14;"));
        quit.setTooltip(new Tooltip("退出（Esc）"));
        quit.setOnAction(e -> Platform.exit());
        quit.addEventFilter(MouseEvent.MOUSE_CLICKED, Event::consume);

        StackPane layer = new StackPane(center, bottom, quit);
        StackPane.setAlignment(center, Pos.CENTER);
        StackPane.setAlignment(bottom, Pos.BOTTOM_CENTER);
        StackPane.setAlignment(quit, Pos.TOP_RIGHT);
        StackPane.setMargin(quit, new Insets(22, 26, 0, 0));

        // 点击空白处也等于按下电源键
        layer.setOnMouseClicked(e -> start());
        return layer;
    }

    private Button buildSkipButton() {
        Button b = new Button("跳过 \u203A");
        b.setFocusTraversable(false);
        b.setVisible(false);
        b.setStyle("-fx-background-color: rgba(255,255,255,0.10); -fx-text-fill: #DDE3EC;"
                + " -fx-background-radius: 16; -fx-padding: 7 16 7 16; -fx-font-size: 12px;"
                + " -fx-cursor: hand;");
        b.setOnAction(e -> reveal());
        b.addEventFilter(MouseEvent.MOUSE_CLICKED, Event::consume);
        StackPane.setAlignment(b, Pos.TOP_RIGHT);
        StackPane.setMargin(b, new Insets(22, 26, 0, 0));
        return b;
    }

    public void show() {
        Rectangle2D vb = Screen.getPrimary().getVisualBounds();
        double w = Math.min(1280, vb.getWidth() * 0.92);
        double h = Math.min(820, vb.getHeight() * 0.90);
        Scene scene = new Scene(root, w, h, Color.BLACK);
        stage.initStyle(StageStyle.UNDECORATED);
        stage.setScene(scene);
        stage.setTitle("课程论文写作协作系统");
        java.net.URL iconUrl = IntroScreen.class.getResource("/app.png");
        if (iconUrl != null) {
            stage.getIcons().add(new Image(iconUrl.toExternalForm()));
        }
        stage.setX(vb.getMinX() + (vb.getWidth() - w) / 2);
        stage.setY(vb.getMinY() + (vb.getHeight() - h) / 2);
        stage.setAlwaysOnTop(true);
        stage.show();

        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                if (started) {
                    reveal();
                } else {
                    Platform.exit();
                }
            } else if (e.getCode() == KeyCode.SPACE || e.getCode() == KeyCode.ENTER) {
                start();
            }
        });
        scene.setOnMouseClicked(e -> {
            if (started && System.currentTimeMillis() - startedAt > 900) {
                reveal();
            }
        });
    }

    private void start() {
        if (started) {
            return;
        }
        started = true;
        startedAt = System.currentTimeMillis();
        hintLabel.setText("正在启动");
        ScaleTransition press = new ScaleTransition(Duration.millis(90), powerButton);
        press.setToX(0.94);
        press.setToY(0.94);
        press.setOnFinished(e -> {
            FadeTransition fade = new FadeTransition(Duration.millis(320), switchLayer);
            fade.setToValue(0);
            fade.setOnFinished(x -> switchLayer.setVisible(false));
            fade.play();
            skipButton.setVisible(true);
            FadeTransition skipFade = new FadeTransition(Duration.millis(450), skipButton);
            skipFade.setFromValue(0);
            skipFade.setToValue(0.95);
            skipFade.setDelay(Duration.millis(600));
            skipFade.play();
            playIntro();
        });
        press.play();
    }

    private void playIntro() {
        setCursor(Cursor.NONE);
        URI uri = resolveMedia();
        if (uri == null) {
            waitThenReveal(900);
            return;
        }
        try {
            Media media = new Media(uri.toString());
            player = new MediaPlayer(media);
            player.setOnReady(this::updateViewport);
            player.setAutoPlay(false);
            player.setMute(true);
            player.setCycleCount(1);
            mediaView.setMediaPlayer(player);

            FadeTransition fadeIn = new FadeTransition(Duration.millis(280), mediaView);
            fadeIn.setFromValue(0);
            fadeIn.setToValue(1);
            fadeIn.play();

            player.setOnError(() -> waitThenReveal(400));
            player.setOnEndOfMedia(this::reveal);
            player.currentTimeProperty().addListener((o, ov, nv) -> {
                Duration total = player.getTotalDuration();
                if (total != null && !total.isUnknown() && total.greaterThan(Duration.ZERO)
                        && total.subtract(nv).lessThan(Duration.millis(1500))) {
                    reveal();
                }
            });
            player.play();
        } catch (Exception e) {
            waitThenReveal(600);
        }
    }

    /** 按“覆盖”方式裁切视频，避免非 16:9 屏幕出现黑边。 */
    private void updateViewport() {
        if (player == null) {
            return;
        }
        Media media = player.getMedia();
        double vw = media.getWidth();
        double vh = media.getHeight();
        double w = root.getWidth();
        double h = root.getHeight();
        if (vw <= 0 || vh <= 0 || w <= 0 || h <= 0) {
            return;
        }
        double scale = Math.max(w / vw, h / vh);
        double cw = w / scale;
        double ch = h / scale;
        mediaView.setViewport(new Rectangle2D((vw - cw) / 2, (vh - ch) / 2, cw, ch));
    }

    private void waitThenReveal(double millis) {
        PauseTransition pause = new PauseTransition(Duration.millis(millis));
        pause.setOnFinished(e -> reveal());
        pause.play();
    }

    private void reveal() {
        if (revealed) {
            return;
        }
        revealed = true;
        skipButton.setVisible(false);
        if (player != null) {
            player.pause();
        }
        setCursor(Cursor.DEFAULT);
        onReveal.run();

        FadeTransition out = new FadeTransition(Duration.millis(1150), root);
        out.setFromValue(1);
        out.setToValue(0);
        out.setDelay(Duration.millis(160));
        out.setOnFinished(e -> {
            stage.close();
            dispose();
        });
        out.play();
    }

    private void setCursor(Cursor cursor) {
        if (stage.getScene() != null) {
            stage.getScene().setCursor(cursor);
        }
    }

    private void dispose() {
        if (player != null) {
            try {
                player.stop();
                player.dispose();
            } catch (Exception ignored) {
            }
            player = null;
        }
    }

    private static URI resolveMedia() {
        List<Path> candidates = new ArrayList<>();
        String env = System.getenv("PAPER_INTRO");
        if (env != null && !env.isBlank()) {
            candidates.add(Path.of(env));
        }
        candidates.add(Path.of("intro.mp4"));
        String appPath = System.getProperty("jpackage.app-path");
        if (appPath != null && !appPath.isBlank()) {
            Path dir = Path.of(appPath).getParent();
            if (dir != null) {
                candidates.add(dir.resolve("intro.mp4"));
                candidates.add(dir.resolve("app").resolve("intro.mp4"));
            }
        }
        for (Path p : candidates) {
            try {
                if (Files.isRegularFile(p)) {
                    return p.toAbsolutePath().toUri();
                }
            } catch (Exception ignored) {
            }
        }
        try (InputStream in = IntroScreen.class.getResourceAsStream("/intro.mp4")) {
            if (in != null) {
                Path tmp = Files.createTempFile("paper-coach-intro-", ".mp4");
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                tmp.toFile().deleteOnExit();
                return tmp.toUri();
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
