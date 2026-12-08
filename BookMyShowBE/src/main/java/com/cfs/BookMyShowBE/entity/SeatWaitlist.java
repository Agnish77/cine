package com.cfs.BookMyShowBE.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "seat_waitlist",
        uniqueConstraints = @UniqueConstraint(name = "uk_waitlist_show_customer", columnNames = {"show_id", "customer_id"})
)
public class SeatWaitlist {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "show_id", nullable = false)
    private Show show;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(name = "desired_seats", nullable = false)
    private int desiredSeats;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WaitlistStatus status = WaitlistStatus.WAITING;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "notified_at")
    private LocalDateTime notifiedAt;

    public SeatWaitlist() {
    }

    public SeatWaitlist(Show show, Customer customer, int desiredSeats) {
        this.show = show;
        this.customer = customer;
        this.desiredSeats = desiredSeats;
        this.status = WaitlistStatus.WAITING;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Show getShow() {
        return show;
    }

    public Customer getCustomer() {
        return customer;
    }

    public int getDesiredSeats() {
        return desiredSeats;
    }

    public void setDesiredSeats(int desiredSeats) {
        this.desiredSeats = desiredSeats;
    }

    public WaitlistStatus getStatus() {
        return status;
    }

    public void setStatus(WaitlistStatus status) {
        this.status = status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getNotifiedAt() {
        return notifiedAt;
    }

    public void markNotified() {
        this.status = WaitlistStatus.NOTIFIED;
        this.notifiedAt = LocalDateTime.now();
    }

    public void resetWaiting(int desiredSeats) {
        this.desiredSeats = desiredSeats;
        this.status = WaitlistStatus.WAITING;
        this.createdAt = LocalDateTime.now();
        this.notifiedAt = null;
    }
}
