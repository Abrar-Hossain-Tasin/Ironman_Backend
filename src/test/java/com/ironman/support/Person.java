package com.ironman.support;

import java.util.UUID;

/** Somebody who is signed in. */
public record Person(UUID id, String name, String email, String phone, Api api) {}
