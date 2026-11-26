package edu.ucsf.rbvi.stringApp.internal.model;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Enumerates the STRING evidence channels (databases, text mining, experiments,
 * coexpression, neighborhood, co-occurrence, gene fusions, similarity), each paired with
 * a default display color, and provides helpers to get the ordered list of channels for
 * a given network type and a name-to-color map for all channels.
 */
public enum EvidenceType {

	// Channel colors as drawn by STRING 12.5 in its evidence view
	DATABASES("databases", new Color(31,120,180)), // Dark blue
	TEXTMINING("textmining", new Color(166,206,227)), // Light blue
	EXPERIMENTS("experiments", new Color(227,26,28)), // Red
	COEXPRESSION("coexpression", new Color(254,178,76)), // Orange
	NEIGHBORHOOD("neighborhood", new Color(28,140,30)), // Dark green
	COOCCURRENCE("cooccurrence", new Color(118,201,98)), // Green
	GENEFUSIONS("fusion", new Color(178,223,138)), // Light green
	SIMILARITY("similarity", new Color(163, 161, 255)); // Lila
	
	String name;
	Color color;

	EvidenceType(String name, Color color) {
		this.name = name;
		this.color = color;
	}

	public Color getColor() { return color; }
	
	public String toString() { return name; }
	
	public static List<String> getOrderedEvidenceTypes(String netType) {
		if (netType != null && (netType.equals(NetworkType.PHYSICAL.toString()) 
		                        || netType.equals(NetworkType.REGULATORY.toString())))
			return new ArrayList<String>(Arrays.asList(DATABASES.name, TEXTMINING.name, EXPERIMENTS.name));
		else // assume it is functional
			return new ArrayList<String>(Arrays.asList(DATABASES.name, TEXTMINING.name, EXPERIMENTS.name, COEXPRESSION.name,
					NEIGHBORHOOD.name, COOCCURRENCE.name, GENEFUSIONS.name));
	}
	
	public static Map<String, Color> getEvidenceColors() {
		Map<String, Color> channelColors = new HashMap<String, Color>();
		// Set up our default channel colors
		channelColors.put(DATABASES.name, DATABASES.color);
		channelColors.put(TEXTMINING.name, TEXTMINING.color);
		channelColors.put(EXPERIMENTS.name, EXPERIMENTS.color);
		channelColors.put(COEXPRESSION.name, COEXPRESSION.color);
		channelColors.put(NEIGHBORHOOD.name, NEIGHBORHOOD.color);
		channelColors.put(COOCCURRENCE.name, COOCCURRENCE.color); 
		channelColors.put(GENEFUSIONS.name, GENEFUSIONS.color);
		channelColors.put(SIMILARITY.name, SIMILARITY.color); 
		return channelColors;
	}
	
}
