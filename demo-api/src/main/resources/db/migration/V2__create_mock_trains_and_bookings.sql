CREATE TABLE trains (
    train_id VARCHAR(20) PRIMARY KEY,
    train_name VARCHAR(100) NOT NULL,
    origin VARCHAR(100) NOT NULL,
    destination VARCHAR(100) NOT NULL,
    departure_time TIME NOT NULL,
    available_seats INTEGER NOT NULL CHECK (available_seats >= 0),
    total_seats INTEGER NOT NULL CHECK (total_seats > 0),
    CHECK (available_seats <= total_seats)
);

CREATE TABLE bookings (
    booking_id UUID PRIMARY KEY,
    train_id VARCHAR(20) NOT NULL REFERENCES trains (train_id),
    seats INTEGER NOT NULL CHECK (seats BETWEEN 1 AND 6),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO trains (
    train_id, train_name, origin, destination, departure_time, available_seats, total_seats
) VALUES
    ('KK101', 'Koi-Koi Sunrise', 'Pune', 'Mumbai', '06:30', 18, 18),
    ('KK102', 'Koi-Koi Coast', 'Pune', 'Mumbai', '10:15', 12, 12),
    ('KK201', 'Koi-Koi Garden', 'Mumbai', 'Pune', '08:45', 16, 16),
    ('KK301', 'Koi-Koi Blossom', 'Delhi', 'Agra', '09:20', 20, 20);
