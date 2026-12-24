package com.tomatolive.order.presentation;

import com.tomatolive.order.application.service.CurrentActor;

/**
 * Resolves the authenticated caller strictly from the verified security context.
 * Keeps the order module independent of the auth module.
 */
public interface CurrentActorProvider {

    CurrentActor requireCurrentActor();
}
