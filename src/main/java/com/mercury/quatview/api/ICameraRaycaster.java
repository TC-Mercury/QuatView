package com.mercury.quatview.api;

import org.joml.Vector3d;

@FunctionalInterface
public interface ICameraRaycaster {

    double traceFraction(Vector3d from, Vector3d to);
}