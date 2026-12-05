package com.jg.sistema.movie.application.port.in;

import java.util.UUID;

public interface DeleteMovieUseCase {
    void deleteMovie(UUID id);
}
