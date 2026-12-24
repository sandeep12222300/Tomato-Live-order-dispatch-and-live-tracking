-- V1__init_schema.sql
-- Baseline schema for TomatoLive.
-- Each domain module will add its own versioned migration files.

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- Shared audit columns are applied per-table in subsequent migrations.
-- This baseline simply ensures the extension is available for UUID generation.
