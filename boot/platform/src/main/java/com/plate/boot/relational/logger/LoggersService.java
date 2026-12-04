package com.plate.boot.relational.logger;

import com.plate.boot.commons.query.QueryFragment;
import com.plate.boot.commons.utils.BeanUtils;
import com.plate.boot.commons.utils.DatabaseUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;

/**
 * Service class responsible for handling operations related to loggers, including searching,
 * paging, saving, and scheduled cleanup of outdated log records.
 */
@Log4j2
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "loggers")
public class LoggersService {

    private final LoggersRepository loggersRepository;

    /**
     * Searches for loggers based on the provided request and pagination information.
     *
     * @param request  A LoggerReq object containing criteria for filtering loggers.
     * @param pageable Pagination details defining how the results should be sliced.
     * @return A Flux of Logger objects matching the search criteria, respecting the specified pagination.
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':data'",
            unless = "#result == null || #result.isEmpty()")
    public Flux<LoggerRes> search(LoggerReq request, Pageable pageable) {
        QueryFragment queryFragment = request.query().pageable(pageable);
        return DatabaseUtils.query(queryFragment.querySql(), queryFragment, LoggerRes.class);
    }

    /**
     * Retrieves a paginated list of loggers based on the provided request and pagination details.
     *
     * @param request  A {@link LoggerReq} object containing criteria to filter loggers.
     * @param pageable A {@link Pageable} instance specifying pagination information like page number, size, sorting, etc.
     * @return A {@link Mono} emitting a {@link Page} of {@link Logger} objects that match the given criteria,
     * respecting the specified pagination and sorted accordingly. The {@link Page} includes both content and
     * metadata such as total elements, page number, and page size.
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':page'", sync = true)
    public Mono<Page<LoggerRes>> page(LoggerReq request, Pageable pageable) {
        var searchMono = this.search(request, pageable).collectList();
        QueryFragment queryFragment = request.query();
        var countMono = DatabaseUtils.count(queryFragment.countSql(), queryFragment);
        return searchMono.zipWith(countMono)
                .map(tuple2 -> new PageImpl<>(tuple2.getT1(), pageable, tuple2.getT2()));
    }

    /**
     * Operates on a given {@link LoggerReq} by converting it into a {@link Logger}
     * entity and saving it using the {@link #save(Logger)} method. After the termination
     * of the save operation, the cache is cleared to ensure fresh data is fetched on subsequent queries.
     *
     * @param request The {@link LoggerReq} containing details necessary to create or update a {@link Logger} entity.
     * @return A {@link Mono} emitting the saved {@link Logger} entity upon successful completion of the save operation.
     */
    @CacheEvict(allEntries = true)
    public Mono<Logger> operate(LoggerReq request) {
        var loggerMono = this.loggersRepository.findByCode(request.getCode()).defaultIfEmpty(request.toLogger());
        loggerMono = loggerMono.flatMap(data -> {
            BeanUtils.copyProperties(request, data);
            return this.save(data);
        });
        return loggerMono;
    }

    /**
     * Persists a {@link Logger} entity to the database. Determines whether the operation
     * should be an insert or an update based on the entity's state. If the logger is deemed
     * new (its ID is not set), it will be inserted. Otherwise, it fetches the existing
     * record from the database, preserves the creation timestamp, and updates the record.
     *
     * @param logger The {@link Logger} entity to save. Must not be {@code null}.
     * @return A {@link Mono} emitting the saved {@link Logger} entity after the operation completes.
     * Emits the entity whether it was inserted or updated.
     * @throws IllegalArgumentException if the {@code logger} is {@code null}.
     */
    public Mono<Logger> save(Logger logger) {
        if (logger.isNew()) {
            return this.loggersRepository.save(logger);
        } else {
            return this.loggersRepository.findById(logger.getId()).flatMap(old -> {
                logger.setCreatedAt(old.getCreatedAt());
                return this.loggersRepository.save(logger);
            });
        }
    }

    /**
     * Scheduled task to clear outdated log records.
     * <p>
     * This method is scheduled to run daily at 1 AM. It deletes log records whose creation time is older
     * than one year from the current date. The result of the deletion operation is logged.
     * </p>
     */
    @Scheduled(cron = "0 0 1 * * ?")
    public void clearLoggers() {
        this.loggersRepository.deleteByCreatedAtBefore(LocalDateTime.now().minusYears(1))
                .subscribe(res -> log.info("CLEAN UP EXPIRED LOGS: {}", res),
                        throwable -> log.error("Failed to clean up expired logs", throwable));
    }

    /**
     * Event listener for processing logger events.
     * <p>
     * This method listens for {@link LoggerEvent} instances. If the event kind is INSERT, it converts the event's
     * entity to a {@link Logger} and saves it using the {@link #operate(LoggerReq)} method. The result of the save
     * operation is logged.
     * </p>
     *
     * @param event The {@link LoggerEvent} to process.
     */
    @EventListener(LoggerEvent.class)
    public void processLoggerEvent(LoggerEvent event) {
        if (event.getKind() == LoggerEvent.Kind.INSERT) {
            var logger = event.getEntity();
            this.operate(logger).subscribe(res ->
                            log.debug("{}Client request log save result. log code: {}, id: {}",
                                    res.getPrefix(), res.getCode(), res.getId()),
                    throwable -> log.error("Failed to save client request log", throwable));
        }
    }
}