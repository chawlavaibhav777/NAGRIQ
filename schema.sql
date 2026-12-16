-- =========================================================================
-- NAGRIQ (नागरिक / ਨਾਗਰਿਕ) - Citizen Services & Queue Management System
-- Database Schema for MySQL / MariaDB (JDBC Connectivity)
-- =========================================================================

CREATE DATABASE IF NOT EXISTS nagriq_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE nagriq_db;

-- 1. Services Table
CREATE TABLE IF NOT EXISTS services (
    id VARCHAR(50) PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    state VARCHAR(50) NOT NULL,
    category VARCHAR(100) NOT NULL,
    department VARCHAR(200) NOT NULL,
    portal_name VARCHAR(200),
    portal_url VARCHAR(255),
    statutory_days INT DEFAULT 7,
    govt_fee INT DEFAULT 0,
    kiosk_fee INT DEFAULT 0,
    physical_appearance BOOLEAN DEFAULT FALSE,
    description TEXT,
    required_docs TEXT,
    optional_docs TEXT,
    eligibility TEXT,
    steps_to_apply TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 2. Facilitation Centers / District Offices Table
CREATE TABLE IF NOT EXISTS offices (
    id VARCHAR(50) PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    state VARCHAR(50) NOT NULL,
    district VARCHAR(100) NOT NULL,
    office_type VARCHAR(100),
    address TEXT,
    pincode VARCHAR(20),
    phone VARCHAR(50),
    email VARCHAR(100),
    working_hours VARCHAR(100),
    active_counters INT DEFAULT 4,
    supported_services TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 3. Citizen Appointments & Tokens Table
CREATE TABLE IF NOT EXISTS bookings (
    booking_id VARCHAR(50) PRIMARY KEY,
    token_number VARCHAR(50) NOT NULL UNIQUE,
    citizen_name VARCHAR(100) NOT NULL,
    citizen_mobile VARCHAR(20) NOT NULL,
    citizen_email VARCHAR(100),
    aadhaar_last4 VARCHAR(10),
    state VARCHAR(50),
    district VARCHAR(100),
    office_id VARCHAR(50),
    office_name VARCHAR(200),
    service_id VARCHAR(50),
    service_name VARCHAR(200),
    booking_date VARCHAR(20) NOT NULL,
    slot_time VARCHAR(50) NOT NULL,
    counter_number INT DEFAULT 1,
    status VARCHAR(30) DEFAULT 'BOOKED',
    created_at VARCHAR(50),
    notes TEXT,
    INDEX idx_office_date (office_id, booking_date),
    INDEX idx_status (status)
);
