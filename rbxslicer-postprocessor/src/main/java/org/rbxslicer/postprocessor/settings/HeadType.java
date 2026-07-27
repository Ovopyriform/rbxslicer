package org.rbxslicer.postprocessor.settings;

/**
 * The 3 constants of the legacy {@code Head.HeadType} that {@code TimeAndVolumeCalc}/
 * {@code OutputVerifier} actually read. Duplicated locally rather than adding a cross-module
 * {@code requires org.rbxslicer.printhead} for a 3-constant enum (§19 decision, module CLAUDE.md).
 */
public enum HeadType
{
	STYLUS_HEAD,
	SINGLE_MATERIAL_HEAD,
	DUAL_MATERIAL_HEAD
}
