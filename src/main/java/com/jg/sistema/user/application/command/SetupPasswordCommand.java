package com.jg.sistema.user.application.command;

public record SetupPasswordCommand(
        String code,
        String newPassword,
        String confirmNewPassword
) {
}
