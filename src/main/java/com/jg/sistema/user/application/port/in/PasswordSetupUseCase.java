package com.jg.sistema.user.application.port.in;

import com.jg.sistema.user.application.command.SetupPasswordCommand;

public interface PasswordSetupUseCase {
    void requestSetupCode();
    void setPassword(SetupPasswordCommand command);
}
