package com.accommodationfinder.service;

import com.accommodationfinder.dto.RoomDtos.*;
import com.accommodationfinder.exception.ResourceNotFoundException;
import com.accommodationfinder.exception.BadRequestException;
import com.accommodationfinder.mapper.RoomMapper;
import com.accommodationfinder.model.*;
import com.accommodationfinder.repository.*;
import com.accommodationfinder.security.SecurityUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@Service
public class RoomService {

    private final RoomRepository roomRepository;
    private final ReviewRepository reviewRepository;
    private final FavoriteRepository favoriteRepository;
    private final BookingRepository bookingRepository;
    private final MessageRepository messageRepository;
    private final RoomMapper roomMapper;
    private final NotificationService notificationService;
    private final GeocodingService geocodingService;
    private final ScamDetectionService scamDetectionService;
    private final HousingAidService housingAidService;
    private final BookingService bookingService;

    public RoomService(RoomRepository roomRepository,
                       ReviewRepository reviewRepository,
                       FavoriteRepository favoriteRepository,
                       BookingRepository bookingRepository,
                       MessageRepository messageRepository,
                       RoomMapper roomMapper,
                       NotificationService notificationService,
                       GeocodingService geocodingService,
                       ScamDetectionService scamDetectionService,
                       HousingAidService housingAidService,
                       BookingService bookingService) {
        this.roomRepository = roomRepository;
        this.reviewRepository = reviewRepository;
        this.favoriteRepository = favoriteRepository;
        this.bookingRepository = bookingRepository;
        this.messageRepository = messageRepository;
        this.roomMapper = roomMapper;
        this.notificationService = notificationService;
        this.geocodingService = geocodingService;
        this.scamDetectionService = scamDetectionService;
        this.housingAidService = housingAidService;
        this.bookingService = bookingService;
    }

    // ---------------------------------------------------------------- queries

    @Transactional(readOnly = true)
    public Page<RoomResponse> search(RoomSearchCriteria criteria, Pageable pageable) {
        Set<String> allowedSorts = Set.of("id", "title", "city", "price", "sizeSqm", "createdAt", "updatedAt");
        if (pageable.getSort().stream().anyMatch(order -> !allowedSorts.contains(order.getProperty()))) {
            throw new BadRequestException("Unsupported sort field");
        }
        Page<Room> page = roomRepository.findAll(RoomSpecifications.fromCriteria(criteria), pageable);
        return decorate(page);
    }

    @Transactional(readOnly = true)
    public Page<RoomResponse> findByLandlord(Long landlordId, Pageable pageable) {
        return decorate(roomRepository.findByLandlordId(landlordId, pageable));
    }

    @Transactional(readOnly = true)
    public RoomResponse findById(Long id) {
        Room room = getVisibleEntity(id);
        double average = reviewRepository.averageRatingForRoom(id);
        long count = reviewRepository.countByRoomId(id);
        Boolean favorite = SecurityUtils.currentUser()
                .map(user -> favoriteRepository.existsByUserIdAndRoomId(user.getId(), id))
                .orElse(null);
        return roomMapper.toResponse(room, average, count, favorite);
    }

    /** A listing the current visitor may see: a hidden one is a 404 to all but its owner and admins. */
    @Transactional(readOnly = true)
    public Room getVisibleEntity(Long id) {
        Room room = getEntity(id);
        boolean canSeeHidden = SecurityUtils.currentUser().map(user ->
                SecurityUtils.isAdmin(user) || room.getLandlord().getId().equals(user.getId())).orElse(false);
        if (room.isHidden() && !canSeeHidden) throw new ResourceNotFoundException("Room", id);
        return room;
    }

    @Transactional(readOnly = true)
    public Room getEntity(Long id) {
        return roomRepository.findByIdWithLandlord(id)
                // A banned landlord's listing is gone for everyone but the admins who banned them.
                .filter(room -> room.getLandlord().isEnabled()
                        || SecurityUtils.currentUser().map(SecurityUtils::isAdmin).orElse(false))
                .orElseThrow(() -> new ResourceNotFoundException("Room", id));
    }

    @Transactional(readOnly = true)
    public List<String> listCities() {
        return roomRepository.findDistinctCities();
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public RoomResponse create(RoomRequest request, User landlord) {
        // An unconfirmed address is the cheapest identity a scammer can have.
        AuthService.requireVerifiedEmail(landlord, "publish a listing");
        Room room = new Room();
        roomMapper.apply(request, room);
        room.setLandlord(landlord);
        if (request.available() == null) {
            room.setAvailable(Boolean.TRUE);
        }
        enrich(room);
        Room saved = roomRepository.save(room);

        RoomResponse response = roomMapper.toResponse(saved, 0d, 0L, Boolean.FALSE);
        notificationService.roomPublished(response);
        return response;
    }

    @Transactional
    public RoomResponse update(Long id, RoomRequest request, User actor) {
        Room room = getEntity(id);
        SecurityUtils.requireOwnerOrAdmin(actor, room.getLandlord().getId(), "edit this listing");

        boolean wasAvailable = Boolean.TRUE.equals(room.getAvailable());
        boolean pinIsStale = addressChanged(room, request) && !pinMovedByHand(room, request);
        roomMapper.apply(request, room);
        if (pinIsStale) {
            // The form sends the old coordinates back. Forget them so enrich() looks the new
            // address up; if that lookup fails, no pin is better than a pin on the wrong flat.
            room.setLatitude(null);
            room.setLongitude(null);
            room.setInseeCode(null);
        }
        enrich(room);
        Room saved = roomRepository.save(room);

        RoomResponse response = roomMapper.toResponse(saved,
                reviewRepository.averageRatingForRoom(id),
                reviewRepository.countByRoomId(id),
                null);

        notificationService.roomUpdated(response);
        if (wasAvailable != Boolean.TRUE.equals(saved.getAvailable())) {
            notificationService.availabilityChanged(new AvailabilityEvent(
                    saved.getId(), saved.getAvailable(), saved.getTitle(), saved.getCity()));
        }
        return response;
    }

    @Transactional
    public RoomResponse updateAvailability(Long id, boolean available, User actor) {
        Room room = getEntity(id);
        SecurityUtils.requireOwnerOrAdmin(actor, room.getLandlord().getId(), "change this listing");

        room.setAvailable(available);
        Room saved = roomRepository.save(room);

        notificationService.availabilityChanged(new AvailabilityEvent(
                saved.getId(), available, saved.getTitle(), saved.getCity()));

        return roomMapper.toResponse(saved,
                reviewRepository.averageRatingForRoom(id),
                reviewRepository.countByRoomId(id),
                null);
    }

    @Transactional
    public void delete(Long id, User actor) {
        Room room = getEntity(id);
        SecurityUtils.requireOwnerOrAdmin(actor, room.getLandlord().getId(), "delete this listing");
        // Same lock a booking request takes, so none can slip in while the listing goes.
        roomRepository.findByIdWithLandlordForUpdate(id);
        // An admin must be able to pull a scam even when a stay was already accepted on it.
        bookingService.closeForRemovedListing(id, SecurityUtils.isAdmin(actor));
        favoriteRepository.deleteByRoomId(id);
        room.markDeleted();
        roomRepository.save(room);
        notificationService.availabilityChanged(new AvailabilityEvent(id, false, room.getTitle(), room.getCity()));
    }

    // ---------------------------------------------------------------- stats

    @Transactional(readOnly = true)
    public LandlordStats landlordStats(Long landlordId) {
        return new LandlordStats(
                roomRepository.countByLandlordId(landlordId),
                roomRepository.countByLandlordIdAndAvailableTrue(landlordId),
                bookingRepository.countByRoomLandlordIdAndStatus(landlordId, BookingStatus.PENDING),
                bookingRepository.countByRoomLandlordIdAndStatus(landlordId, BookingStatus.CONFIRMED),
                messageRepository.countByRecipientIdAndReadFalse(landlordId));
    }

    // ---------------------------------------------------------------- helpers

    private static boolean addressChanged(Room room, RoomRequest request) {
        return !sameText(room.getAddress(), request.address())
                || !sameText(room.getPostalCode(), request.postalCode())
                || !sameText(room.getCity(), request.city());
    }

    /** True when the landlord typed new coordinates in the same edit: theirs win over a lookup. */
    private static boolean pinMovedByHand(Room room, RoomRequest request) {
        return request.latitude() != null && request.longitude() != null
                && (!sameNumber(room.getLatitude(), request.latitude())
                    || !sameNumber(room.getLongitude(), request.longitude()));
    }

    private static boolean sameText(String a, String b) {
        return (a == null ? "" : a.trim()).equalsIgnoreCase(b == null ? "" : b.trim());
    }

    /** compareTo, because equals() says 48.85 and 48.850000 are different. */
    private static boolean sameNumber(BigDecimal a, BigDecimal b) {
        return a != null && b != null && a.compareTo(b) == 0;
    }

    /**
     * Fills in everything the landlord should not have to work out themselves.
     *
     * <p>Nobody knows their flat's latitude. Asking for it guarantees either a blank field or
     * a wrong one, and without coordinates the listing never appears on the map and we cannot
     * tell a student how far it is from campus. So we look the address up instead, and while
     * we are there we record the INSEE code and the CAF rent-ceiling zone, which is what the
     * housing-aid estimate depends on.
     *
     * <p>Then we score it for the scam patterns that target newcomers. Doing it on save means
     * a moderator sees a flagged listing straight away rather than after somebody is defrauded.
     */
    private void enrich(Room room) {
        boolean missingCoordinates = room.getLatitude() == null || room.getLongitude() == null;

        if (missingCoordinates && room.getAddress() != null && !room.getAddress().isBlank()) {
            geocodingService.geocode(room.getAddress(), room.getPostalCode(), room.getCity())
                    .ifPresent(result -> {
                        room.setLatitude(result.latitude());
                        room.setLongitude(result.longitude());
                        room.setInseeCode(result.inseeCode());
                        if (room.getPostalCode() == null || room.getPostalCode().isBlank()) {
                            room.setPostalCode(result.postcode());
                        }
                    });
        }

        room.setHousingZone(housingAidService.zoneForPostcode(room.getPostalCode()));
        scamDetectionService.rescore(room);
    }

    /**
     * Adds ratings and the caller's favourite flags to a page of rooms using
     * two extra queries in total rather than two per row.
     */
    private Page<RoomResponse> decorate(Page<Room> page) {
        List<Long> ids = page.getContent().stream().map(Room::getId).toList();
        if (ids.isEmpty()) {
            return page.map(room -> roomMapper.toResponse(room, 0d, 0L, null));
        }

        Map<Long, double[]> ratings = new HashMap<>();
        for (Object[] row : reviewRepository.aggregateRatings(ids)) {
            Long roomId = ((Number) row[0]).longValue();
            double average = row[1] == null ? 0d : ((Number) row[1]).doubleValue();
            double count = row[2] == null ? 0d : ((Number) row[2]).doubleValue();
            ratings.put(roomId, new double[]{average, count});
        }

        Set<Long> favorites = SecurityUtils.currentUser()
                .map(user -> new HashSet<>(favoriteRepository.findRoomIdsByUserId(user.getId())))
                .orElseGet(HashSet::new);
        boolean authenticated = SecurityUtils.currentUser().isPresent();

        return page.map(room -> {
            double[] rating = ratings.getOrDefault(room.getId(), new double[]{0d, 0d});
            return roomMapper.toResponse(room, rating[0], (long) rating[1],
                    authenticated ? favorites.contains(room.getId()) : null);
        });
    }
}
