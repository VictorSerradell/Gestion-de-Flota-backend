package com.company.flota.dto;

public record AuthRequest(
        String username,
        String password
) {}