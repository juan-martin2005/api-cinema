package com.jg.sistema.movie.application.service;

import com.jg.sistema.movie.application.port.in.CreateMovieUseCase;
import com.jg.sistema.movie.application.port.in.DeleteMovieUseCase;
import com.jg.sistema.movie.application.port.in.GetMovieUseCase;
import com.jg.sistema.movie.application.port.in.UpdateMovieUseCase;
import com.jg.sistema.movie.application.port.out.CloudStorePort;
import com.jg.sistema.movie.application.port.out.MovieRepositoryPort;
import com.jg.sistema.movie.domain.exception.EmptyFileException;
import com.jg.sistema.movie.domain.exception.ImageStorageException;
import com.jg.sistema.movie.domain.exception.InvalidTypeFileException;
import com.jg.sistema.movie.domain.exception.MovieAlreadyExistsException;
import com.jg.sistema.movie.domain.exception.MovieNotFoundException;
import com.jg.sistema.movie.domain.model.Movie;
import com.jg.sistema.shared.application.port.CoordinationPort;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MovieService implements GetMovieUseCase, CreateMovieUseCase, UpdateMovieUseCase, DeleteMovieUseCase {

    @Value("${movie.poster.directory}")
    private String DIRECTORY;
    private final MovieRepositoryPort movieRepository;
    @Transactional(readOnly = true)
    public Page<Movie> search(Pageable pageable,String title,String genre) { return movieRepository.search(pageable,title,genre); }
    private final CloudStorePort cloudStorePort;
    private final CoordinationPort coordination;
    private final PlatformTransactionManager transactionManager;

    @Override
    @Transactional(readOnly = true)
    public Movie getById(UUID id) {
        return movieRepository.findById(id).orElseThrow(() -> new MovieNotFoundException("Movie not found with id: " + id));
    }

    @Override
    public void createMovie(Movie movie, MultipartFile file) {
        if (movieRepository.existsByTitle(movie.title())) {
            throw new MovieAlreadyExistsException("Movie already exists with title: " + movie.title());
        }
        String posterUrl = saveFile(file);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            if (movieRepository.existsByTitle(movie.title())) {
                throw new MovieAlreadyExistsException("Movie already exists with title: " + movie.title());
            }
            Movie cMovie = new Movie(
                    movie.id(),
                    movie.title(),
                    movie.description(),
                    posterUrl,
                    movie.classification(),
                    movie.duration(),
                    movie.genre(),
                    movie.isNewRelease(),
                    movie.isPreSale(),
                    movie.openingDate()
            );
            movieRepository.save(cMovie);
        });
    }

    @Override
    public void updateMovie(Movie movie, UUID id, MultipartFile file) {
        Movie existing = movieRepository.findAuthoritativeById(id)
                .orElseThrow(() -> new MovieNotFoundException("Movie not found with id: " + id));
        if (movieRepository.existsByTitleAndIdNot(movie.title(), id)) {
            throw new MovieAlreadyExistsException("Movie already exists with title: " + movie.title());
        }
        if (!Objects.equals(existing.duration(), movie.duration()) && coordination.hasFutureShowTimes(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot change duration while future showtimes exist");
        }

        String uploadedPosterUrl = (file == null || file.isEmpty()) ? null : saveFile(file);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            coordination.lockMovie(id);
            Movie m = movieRepository.findAuthoritativeById(id)
                    .orElseThrow(() -> new MovieNotFoundException("Movie not found with id: " + id));
            if (movieRepository.existsByTitleAndIdNot(movie.title(), id)) {
                throw new MovieAlreadyExistsException("Movie already exists with title: " + movie.title());
            }
            if (!Objects.equals(m.duration(), movie.duration()) && coordination.hasFutureShowTimes(id)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot change duration while future showtimes exist");
            }
            String posterUrl = uploadedPosterUrl != null ? uploadedPosterUrl : m.posterUrl();
            Movie uMovie = new Movie(
                    id,
                    movie.title(),
                    movie.description(),
                    posterUrl,
                    movie.classification(),
                    movie.duration(),
                    movie.genre(),
                    movie.isNewRelease(),
                    movie.isPreSale(),
                    movie.openingDate()
            );
            movieRepository.save(uMovie);
        });
    }

    @Override
    @Transactional
    public void deleteMovie(UUID id) {
        movieRepository.findAuthoritativeById(id)
                .orElseThrow(() -> new MovieNotFoundException("Movie not found with id: " + id));
        coordination.lockMovie(id);
        if (coordination.hasAnyShowTimesForMovie(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot delete movie with scheduled showtimes");
        }
        movieRepository.deleteById(id);
    }

    private String saveFile(MultipartFile file){
        if(file == null || file.isEmpty()){
            throw new EmptyFileException("File is empty");
        }
        try {
            String contentType = file.getContentType();
            validateContentType(contentType);

            Map<String, Object> params = Map.of(
                    "folder", DIRECTORY,
                    "format", "webp",
                    "quality", "auto"
            );

            Map<?, ?> uploadResult = cloudStorePort.upload(file.getBytes(), params);
            return (String) uploadResult.get("secure_url");
        } catch (IOException e) {
            throw new ImageStorageException("Error uploading movie poster to image storage", e);
        }
    }

    private void validateContentType(String contentType){
        if(contentType == null || (!contentType.equals("image/jpeg") && !contentType.equals("image/png") && !contentType.equals("image/webp"))){
            throw new InvalidTypeFileException("Invalid file type. Only JPEG, PNG and WEBP are allowed.");
        }
    }
}
