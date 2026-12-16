package com.van_uber.famapos.controller;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.Label;
import net.rgielen.fxweaver.core.FxmlView;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import net.rgielen.fxweaver.core.FxWeaver;
import javafx.scene.Node;
import com.van_uber.famapos.domain.Operator;
import com.van_uber.famapos.repository.OperatorRepository;
import com.van_uber.famapos.service.UpdateService;
import com.van_uber.famapos.service.UpdateService.UpdateInfo;
import javafx.application.Platform;
import javafx.stage.Modality;
import net.rgielen.fxweaver.core.FxControllerAndView;
import java.util.Optional;
@Component
@FxmlView("login.fxml")
public class LoginController {

    private final FxWeaver fxWeaver;

    @FXML
    private TextField userField;

    @FXML
    private PasswordField passwordField;

    @FXML
    private Label errorLabel;

    @FXML
    private Label versionLabel;

    private final OperatorRepository operatorRepository;
    private final UpdateService updateService;

    @Autowired
    public LoginController(FxWeaver fxWeaver, OperatorRepository operatorRepository, UpdateService updateService) {
        this.fxWeaver = fxWeaver;
        this.operatorRepository = operatorRepository;
        this.updateService = updateService;
    }

    @FXML
    public void initialize() {
        if (versionLabel != null) {
            versionLabel.setText("v" + UpdateService.stripLeadingV(updateService.getCurrentVersion()));
        }

        if (updateService.claimStartupCheck()) {
            checkForUpdatesInBackground();
        }
    }

    private void checkForUpdatesInBackground() {
        Thread checker = new Thread(() -> {
            Optional<UpdateInfo> updateOpt = updateService.checkForUpdate();
            updateOpt.ifPresent(info -> Platform.runLater(() -> showUpdateModalIfStillOnLogin(info)));
        }, "famapos-update-checker");
        checker.setDaemon(true);
        checker.start();
    }

    private void showUpdateModalIfStillOnLogin(UpdateInfo info) {
        if (userField == null || userField.getScene() == null) {
            return;
        }
        if (!(userField.getScene().getWindow() instanceof Stage ownerStage) || !ownerStage.isShowing()) {
            return;
        }
        if (ownerStage.getScene() != userField.getScene()) {
            return;
        }

        FxControllerAndView<UpdateModalController, Parent> controllerAndView =
                fxWeaver.load(UpdateModalController.class);
        Parent modalRoot = controllerAndView.getView().orElseThrow();
        UpdateModalController modalController = controllerAndView.getController();

        Stage modalStage = new Stage();
        modalStage.setTitle("Actualización disponible - FaMa POS");
        modalStage.initOwner(ownerStage);
        modalStage.initModality(Modality.WINDOW_MODAL);
        modalStage.setResizable(false);
        modalStage.setScene(new Scene(modalRoot));

        modalController.initData(info, modalStage);
        modalStage.show();
    }

    @FXML
    public void handleLogin(ActionEvent event) {
        String username = userField.getText();
        String password = passwordField.getText();

        Optional<Operator> opOpt = operatorRepository.findByUsername(username);

        if (opOpt.isPresent() && opOpt.get().getPassword().equals(password)) {
            Parent root = fxWeaver.loadView(SalesController.class);
            Stage stage = (Stage) ((Node) event.getSource()).getScene().getWindow();
            
            // Apply bounds from current screen so it doesnt shrink if it was maximized
            boolean wasMaximized = stage.isMaximized();
            stage.setScene(new Scene(root, 1024, 768));
            
            if (wasMaximized) {
                stage.setMaximized(true);
            } else {
                stage.centerOnScreen();
            }
            
        } else {
            errorLabel.setText("Credenciales inválidas.");
        }
    }
    
    @FXML
    public void onCloseApp(ActionEvent event) {
        javafx.application.Platform.exit();
        System.exit(0);
    }
}
