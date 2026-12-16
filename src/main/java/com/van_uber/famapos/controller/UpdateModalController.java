package com.van_uber.famapos.controller;

import com.van_uber.famapos.service.UpdateService;
import com.van_uber.famapos.service.UpdateService.UpdateInfo;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextArea;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;
import net.rgielen.fxweaver.core.FxmlView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
@FxmlView("update-modal.fxml")
public class UpdateModalController {

    private static final Logger log = LoggerFactory.getLogger(UpdateModalController.class);

    private final UpdateService updateService;

    @FXML
    private Label titleLabel;

    @FXML
    private Label versionSummaryLabel;

    @FXML
    private TextArea notesArea;

    @FXML
    private VBox progressBox;

    @FXML
    private Label statusLabel;

    @FXML
    private ProgressBar progressBar;

    @FXML
    private Label errorLabel;

    @FXML
    private Button laterButton;

    @FXML
    private Button updateButton;

    private UpdateInfo updateInfo;
    private Stage modalStage;
    private boolean updating = false;

    @Autowired
    public UpdateModalController(UpdateService updateService) {
        this.updateService = updateService;
    }

    public void initData(UpdateInfo info, Stage stage) {
        this.updateInfo = info;
        this.modalStage = stage;
        this.updating = false;

        titleLabel.setText("Actualización disponible: " + info.releaseTitle());

        String sizeText = info.assetSizeBytes() > 0
                ? String.format(Locale.US, " (%.1f MB)", info.assetSizeBytes() / 1_048_576.0)
                : "";
        versionSummaryLabel.setText(String.format(
                "Versión instalada: v%s   →   Nueva versión: v%s%s",
                info.currentVersion(),
                info.latestVersion(),
                sizeText
        ));

        notesArea.setText(info.releaseNotes());

        progressBox.setVisible(false);
        progressBox.setManaged(false);
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
        laterButton.setDisable(false);
        updateButton.setDisable(false);
        updateButton.setText("Actualizar ahora");
        laterButton.setText("Más tarde");

        modalStage.setOnCloseRequest(event -> {
            if (updating) {
                event.consume();
            }
        });
    }

    @FXML
    public void handleLater(ActionEvent event) {
        if (!updating && modalStage != null) {
            modalStage.close();
        }
    }

    @FXML
    public void handleUpdate(ActionEvent event) {
        if (updating || updateInfo == null) {
            return;
        }

        updating = true;
        laterButton.setDisable(true);
        updateButton.setDisable(true);
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        progressBox.setVisible(true);
        progressBox.setManaged(true);
        statusLabel.setText("Iniciando actualización...");
        progressBar.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
        if (modalStage != null) {
            modalStage.sizeToScene();
        }

        Task<Void> updateTask = new Task<>() {
            @Override
            protected Void call() throws Exception {
                updateService.downloadAndInstall(updateInfo, (message, progress) ->
                        Platform.runLater(() -> {
                            statusLabel.setText(message);
                            if (progress < 0) {
                                progressBar.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
                            } else {
                                progressBar.setProgress(Math.min(1.0, Math.max(0.0, progress)));
                            }
                        })
                );
                return null;
            }
        };

        updateTask.setOnSucceeded(e -> {
            statusLabel.setText("¡Actualización instalada! Reiniciando FaMa POS...");
            progressBar.setProgress(1.0);
            PauseTransition pause = new PauseTransition(Duration.millis(600));
            pause.setOnFinished(ev -> {
                Platform.exit();
                System.exit(0);
            });
            pause.play();
        });

        updateTask.setOnFailed(e -> {
            updating = false;
            Throwable ex = updateTask.getException();
            String msg = ex != null && ex.getMessage() != null && !ex.getMessage().isBlank()
                    ? ex.getMessage()
                    : "Ocurrió un error inesperado al descargar o instalar la actualización.";
            log.error("Error durante la actualización automática de FaMa POS", ex);

            progressBox.setVisible(false);
            progressBox.setManaged(false);
            errorLabel.setText("No se pudo completar la actualización: " + msg
                    + "\nTu versión actual sigue intacta.");
            errorLabel.setVisible(true);
            errorLabel.setManaged(true);

            updateButton.setText("Reintentar");
            updateButton.setDisable(false);
            laterButton.setText("Cerrar");
            laterButton.setDisable(false);
            if (modalStage != null) {
                modalStage.sizeToScene();
            }
        });

        Thread worker = new Thread(updateTask, "famapos-update-installer");
        worker.setDaemon(true);
        worker.start();
    }
}
