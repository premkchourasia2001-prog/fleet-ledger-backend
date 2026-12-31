package com.fleetledger.service;

import com.fleetledger.model.OwnerSubscription;
import com.fleetledger.model.SubscriptionStatus;
import com.fleetledger.repository.OwnerSubscriptionRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SubscriptionQueueScheduler {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionQueueScheduler.class);

    private static final Set<SubscriptionStatus> ACTIVE_STATUSES = collectStatuses("ACTIVE", "TRIAL");
    private static final Set<SubscriptionStatus> QUEUED_STATUSES =
            collectStatuses("QUEUED", "PENDING", "SCHEDULED");

    private final OwnerSubscriptionRepository subscriptionRepository;
    private final RealtimeEventService realtimeEventService;
    private final AtomicBoolean tickInProgress = new AtomicBoolean(false);
    private final boolean enabled;

    public SubscriptionQueueScheduler(
            OwnerSubscriptionRepository subscriptionRepository,
            RealtimeEventService realtimeEventService,
            @Value("${app.billing.queue-scheduler.enabled:true}") boolean enabled) {
        this.subscriptionRepository = Objects.requireNonNull(subscriptionRepository);
        this.realtimeEventService = Objects.requireNonNull(realtimeEventService);
        this.enabled = enabled;
    }

    @Scheduled(
            fixedDelayString = "${app.billing.queue-scheduler.delay-ms:60000}",
            initialDelayString = "${app.billing.queue-scheduler.initial-delay-ms:15000}")
    public void scheduledRollover() {
        if (!enabled) {
            return;
        }
        if (!tickInProgress.compareAndSet(false, true)) {
            log.debug("Skipping subscription rollover tick; previous tick still running");
            return;
        }
        try {
            processRollovers(Instant.now());
        } catch (Exception ex) {
            log.error("Subscription queue rollover tick failed: {}", ex.getMessage(), ex);
        } finally {
            tickInProgress.set(false);
        }
    }

    @Transactional
    public int processRollovers(Instant now) {
        Instant effectiveNow = now != null ? now : Instant.now();
        Set<Long> candidateOwnerIds = new LinkedHashSet<>();

        // 1. Expire all ACTIVE / TRIAL subscriptions whose end timestamp has passed
        if (!ACTIVE_STATUSES.isEmpty()) {
            List<OwnerSubscription> expiredCandidates =
                    subscriptionRepository.findAllByStatusInAndEndsAtLessThanEqual(
                            ACTIVE_STATUSES, effectiveNow);

            SubscriptionStatus expiredStatus = safeStatus("EXPIRED");
            for (OwnerSubscription sub : expiredCandidates) {
                if (sub == null || sub.getEndsAt() == null || sub.getEndsAt().isAfter(effectiveNow)) {
                    continue;
                }
                if (expiredStatus != null) {
                    sub.setStatus(expiredStatus);
                }
                sub.setUpdatedAt(effectiveNow);
                OwnerSubscription saved = subscriptionRepository.save(sub);
                if (sub.getOwnerId() != null) {
                    candidateOwnerIds.add(sub.getOwnerId());
                    realtimeEventService.publishToOwner(
                            sub.getOwnerId(), "subscription.expired", saved);
                }
                log.info("Expired subscription id={} for ownerId={}", sub.getId(), sub.getOwnerId());
            }
        }

        // 2. Include owners who have QUEUED subscriptions and currently have no ACTIVE plan
        if (!QUEUED_STATUSES.isEmpty()) {
            List<OwnerSubscription> queuedRows = subscriptionRepository.findAllByStatusIn(QUEUED_STATUSES);
            for (OwnerSubscription queued : queuedRows) {
                if (queued != null && queued.getOwnerId() != null) {
                    candidateOwnerIds.add(queued.getOwnerId());
                }
            }
        }

        int promotedCount = 0;
        for (Long ownerId : candidateOwnerIds) {
            if (ownerId == null) {
                continue;
            }
            try {
                if (promoteNextQueuedForOwner(ownerId, effectiveNow)) {
                    promotedCount++;
                }
            } catch (Exception ex) {
                log.error("Failed to promote queued plan for ownerId={}: {}", ownerId, ex.getMessage(), ex);
            }
        }

        return promotedCount;
    }

    @Transactional
    public boolean promoteNextQueuedForOwner(Long ownerId, Instant now) {
        if (ownerId == null || ACTIVE_STATUSES.isEmpty() || QUEUED_STATUSES.isEmpty()) {
            return false;
        }
        Instant effectiveNow = now != null ? now : Instant.now();

        // Guard: never promote if owner already has a non-expired ACTIVE/TRIAL subscription
        List<OwnerSubscription> currentActive =
                subscriptionRepository.findAllByOwnerIdAndStatusIn(ownerId, ACTIVE_STATUSES);
        SubscriptionStatus expiredStatus = safeStatus("EXPIRED");

        boolean hasValidActive = false;
        for (OwnerSubscription sub : currentActive) {
            if (sub == null) {
                continue;
            }
            SubscriptionStatus status = sub.getStatus();
            if (status == null || !ACTIVE_STATUSES.contains(status)) {
                continue;
            }
            if (sub.getEndsAt() != null && !sub.getEndsAt().isAfter(effectiveNow)) {
                if (expiredStatus != null) {
                    sub.setStatus(expiredStatus);
                }
                sub.setUpdatedAt(effectiveNow);
                subscriptionRepository.save(sub);
                continue;
            }
            hasValidActive = true;
        }

        if (hasValidActive) {
            return false;
        }

        // Pick earliest eligible queued subscription (skipping cancelled/refunded rows)
        List<OwnerSubscription> queuedForOwner =
                subscriptionRepository.findAllByOwnerIdAndStatusInOrderByStartsAtAscIdAsc(
                        ownerId, QUEUED_STATUSES);

        OwnerSubscription nextPlan = null;
        for (OwnerSubscription candidate : queuedForOwner) {
            if (candidate == null) {
                continue;
            }
            SubscriptionStatus st = candidate.getStatus();
            if (st == null || !QUEUED_STATUSES.contains(st)) {
                continue;
            }
            if (candidate.getCancelledAt() != null || isRefundState(candidate.getRefundStatus())) {
                continue;
            }
            nextPlan = candidate;
            break;
        }

        if (nextPlan == null) {
            return false;
        }

        Instant newStart = effectiveNow;
        Duration cycleLength = resolveCycleDuration(nextPlan);
        Instant newEnd = newStart.plus(cycleLength);

        SubscriptionStatus activeStatus = safeStatus("ACTIVE");
        if (activeStatus != null) {
            nextPlan.setStatus(activeStatus);
        }
        nextPlan.setStartsAt(newStart);
        nextPlan.setEndsAt(newEnd);
        nextPlan.setUpdatedAt(effectiveNow);
        OwnerSubscription promoted = subscriptionRepository.save(nextPlan);

        // Shift any remaining QUEUED plans so they start immediately after this promoted plan
        compactRemainingQueue(ownerId, queuedForOwner, promoted.getId(), newEnd, effectiveNow);

        realtimeEventService.publishToOwner(ownerId, "subscription.activated", promoted);
        log.info(
                "Promoted queued subscription id={} to ACTIVE for ownerId={} (startsAt={}, endsAt={})",
                promoted.getId(),
                ownerId,
                newStart,
                newEnd);
        return true;
    }

    private void compactRemainingQueue(
            Long ownerId,
            List<OwnerSubscription> queuedForOwner,
            Long promotedId,
            Instant cursorStart,
            Instant now) {
        Instant cursor = cursorStart;
        List<OwnerSubscription> remaining = queuedForOwner.stream()
                .filter(Objects::nonNull)
                .filter(sub -> !Objects.equals(sub.getId(), promotedId))
                .filter(sub -> sub.getCancelledAt() == null && !isRefundState(sub.getRefundStatus()))
                .sorted(Comparator
                        .comparing((OwnerSubscription s) -> s.getStartsAt() != null ? s.getStartsAt() : Instant.MAX)
                        .thenComparing(OwnerSubscription::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        for (OwnerSubscription q : remaining) {
            Duration duration = resolveCycleDuration(q);
            Instant nextStart = cursor;
            Instant nextEnd = nextStart.plus(duration);
            q.setStartsAt(nextStart);
            q.setEndsAt(nextEnd);
            q.setUpdatedAt(now);
            OwnerSubscription shifted = subscriptionRepository.save(q);
            realtimeEventService.publishToOwner(ownerId, "subscription.queued.shifted", shifted);
            cursor = nextEnd;
        }
    }

    private static Duration resolveCycleDuration(OwnerSubscription sub) {
        Instant start = sub.getStartsAt();
        Instant end = sub.getEndsAt();
        if (start != null && end != null && end.isAfter(start)) {
            Duration between = Duration.between(start, end);
            if (!between.isZero() && !between.isNegative()) {
                return between;
            }
        }
        String cycle = sub.getBillingCycle() != null
                ? sub.getBillingCycle().trim().toUpperCase(Locale.ROOT)
                : "MONTHLY";
        return ("YEARLY".equals(cycle) || "ANNUAL".equals(cycle))
                ? Duration.ofDays(365)
                : Duration.ofDays(30);
    }

    private boolean isRefundState(String refundStatus) {
        if (refundStatus == null || refundStatus.isBlank()) {
            return false;
        }
        return switch (refundStatus.trim().toUpperCase(Locale.ROOT)) {
            case "PROCESSING", "INITIATED", "PENDING", "REFUNDED", "PROCESSED" -> true;
            default -> false;
        };
    }

    private static SubscriptionStatus safeStatus(String name) {
        try {
            return SubscriptionStatus.valueOf(name);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Set<SubscriptionStatus> collectStatuses(String... names) {
        EnumSet<SubscriptionStatus> set = EnumSet.noneOf(SubscriptionStatus.class);
        for (String name : names) {
            SubscriptionStatus status = safeStatus(name);
            if (status != null) {
                set.add(status);
            }
        }
        return set;
    }
}