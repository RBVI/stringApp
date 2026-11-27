package edu.ucsf.rbvi.stringApp.internal.utils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.cytoscape.model.CyEdge;
import org.cytoscape.model.CyNetwork;
import org.cytoscape.model.CyNode;
import org.cytoscape.work.TaskMonitor;
import org.cytoscape.work.TaskMonitor.Level;
import org.json.simple.JSONObject;

import edu.ucsf.rbvi.stringApp.internal.io.HttpUtils;
import edu.ucsf.rbvi.stringApp.internal.model.ConnectionException;
import edu.ucsf.rbvi.stringApp.internal.model.Databases;
import edu.ucsf.rbvi.stringApp.internal.model.NetworkType;
import edu.ucsf.rbvi.stringApp.internal.model.Species;
import edu.ucsf.rbvi.stringApp.internal.model.StringManager;
import edu.ucsf.rbvi.stringApp.internal.model.StringNetwork;

/**
 * Fetches the physical and regulatory STRING-DB overlays used by a layered network
 * ({@link NetworkType#LAYERED}) and merges them into an existing, already-built functional
 * network: the physical layer only flags edges the functional network already has (see
 * {@link JSONUtils#markPhysicalEdges}), while the regulatory layer adds its own directed
 * edges on top (see {@link JSONUtils#augmentNetworkFromJSON}). Used wherever a layered
 * network is built or refreshed, so the same two STRING-DB calls aren't duplicated across
 * the tasks that can trigger one (a new search, a network-type change or a confidence change).
 */
public class LayeredNetworkUtils {

	public static List<CyEdge> applyOverlays(StringManager manager, CyNetwork network, Species species,
			String identifiers, int requiredScore, TaskMonitor monitor) {
		List<CyEdge> newEdges = new ArrayList<>();

		Map<String, String> args = new HashMap<>();
		args.put("identifiers", identifiers);
		args.put("required_score", String.valueOf(requiredScore));
		args.put("species", species.toString());
		args.put("caller_identity", StringManager.CallerIdentity);

		// Physical layer: only flag edges the functional network already has
		args.put("network_type", NetworkType.PHYSICAL.getAPIName());
		try {
			if (monitor != null)
				monitor.setStatusMessage("Fetching data from: " + manager.getStringNetworkURL() + " (physical layer)");
			JSONObject physicalResults = HttpUtils.postJSON(manager.getStringNetworkURL(), args, manager);
			JSONUtils.markPhysicalEdges(network, physicalResults);
		} catch (ConnectionException e) {
			if (monitor != null)
				monitor.showMessage(Level.WARN, "Unable to fetch the physical interaction layer: " + e.getMessage());
		}

		// Regulatory layer: not available for viral species, same restriction as a standalone
		// regulatory network
		if (Species.isViral(species)) {
			if (monitor != null)
				monitor.showMessage(Level.WARN, NetworkType.JENSENLAB_UNSUPPORTED_MESSAGE);
			return newEdges;
		}

		args.put("network_type", NetworkType.REGULATORY.getAPIName());
		try {
			if (monitor != null)
				monitor.setStatusMessage("Fetching data from: " + manager.getStringNetworkURL() + " (regulatory layer)");
			JSONObject regulatoryResults = HttpUtils.postJSON(manager.getStringNetworkURL(), args, manager);
			StringNetwork stringNet = manager.getStringNetwork(network);
			JSONUtils.augmentNetworkFromJSON(stringNet, network, newEdges, regulatoryResults, null,
					Databases.STRINGDB.getAPIName(), NetworkType.REGULATORY.getAPIName());
		} catch (ConnectionException e) {
			if (monitor != null)
				monitor.showMessage(Level.WARN, "Unable to fetch the regulatory interaction layer: " + e.getMessage());
		}

		return newEdges;
	}
}
