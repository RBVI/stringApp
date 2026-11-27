package edu.ucsf.rbvi.stringApp.internal.tasks;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.cytoscape.command.StringToModel;
import org.cytoscape.model.CyEdge;
import org.cytoscape.model.CyNetwork;
import org.cytoscape.view.model.CyNetworkView;
import org.cytoscape.view.model.CyNetworkViewManager;
import org.cytoscape.work.AbstractTask;
import org.cytoscape.work.ObservableTask;
import org.cytoscape.work.ProvidesTitle;
import org.cytoscape.work.TaskMonitor;
import org.cytoscape.work.TaskMonitor.Level;
import org.cytoscape.work.Tunable;
import org.cytoscape.work.json.JSONResult;
import org.cytoscape.work.util.BoundedFloat;
import org.cytoscape.work.util.ListSingleSelection;
import org.json.simple.JSONObject;

import edu.ucsf.rbvi.stringApp.internal.io.HttpUtils;
import edu.ucsf.rbvi.stringApp.internal.model.ConnectionException;
import edu.ucsf.rbvi.stringApp.internal.model.Databases;
import edu.ucsf.rbvi.stringApp.internal.model.NetworkType;
import edu.ucsf.rbvi.stringApp.internal.model.Species;
import edu.ucsf.rbvi.stringApp.internal.model.StringManager;

import edu.ucsf.rbvi.stringApp.internal.utils.ColumnNames;
import edu.ucsf.rbvi.stringApp.internal.utils.JSONUtils;
import edu.ucsf.rbvi.stringApp.internal.utils.LayeredNetworkUtils;
import edu.ucsf.rbvi.stringApp.internal.utils.ModelUtils;
import edu.ucsf.rbvi.stringApp.internal.utils.ViewUtils;

/**
 * Task created by {@link ChangeNetTypeTaskFactory} that changes an existing STRING network's
 * type (functional associations, physical interactions or directed regulatory interactions)
 * and/or its confidence score cutoff.
 * When only the confidence is raised it trims low-scoring edges locally; otherwise it re-queries
 * STRING-DB and/or Jensenlab for the current node set (across all species present) at the new
 * type/confidence, replaces the network's edges with the results, updates the stored network
 * type and confidence attributes, adjusts the network name's physical/functional suffix, and
 * refreshes the edge style on any associated view.
 */
public class ChangeNetTypeTask extends AbstractTask implements ObservableTask {
	final StringManager manager;
	CyNetworkView netView;
	NetworkType currentType = NetworkType.FUNCTIONAL;
	float currentConfidence = 0.4f;

	@Tunable (description="Confidence cutoff", 
			longDescription="Confidence score for the STRING interactions to be included in this network. ", 
			exampleStringValue="0.4", 
			gravity=1.0, params="slider=true", required=false)
	public BoundedFloat confidence = new BoundedFloat(0.0f, currentConfidence, 1.0f, false, false);

	@Tunable(description = "Network type",
	         longDescription="Type of the STRING interactions (edges) to be included in the network, either functional associations, physical interactions or directed regulatory interactions.",
	         exampleStringValue="full STRING network",
	         gravity=2.0, required=true)
	public ListSingleSelection<NetworkType> networkType;

	@Tunable(description="Network to change the type for", 
	         longDescription=StringToModel.CY_NETWORK_LONG_DESCRIPTION,
	         exampleStringValue=StringToModel.CY_NETWORK_EXAMPLE_STRING,
	         context="nogui", required=true)
	public CyNetwork network = null;
	
	public ChangeNetTypeTask(final StringManager manager, final CyNetwork network, CyNetworkView netView) {
		this.manager = manager;
		networkType = new ListSingleSelection<>(NetworkType.values());
		if (network != null)
			this.network = network;
		this.netView = netView;
		if (this.network != null) {
			String currentNetType = ModelUtils.getNetworkType(network); 
			if (currentNetType == null)
				currentNetType = NetworkType.FUNCTIONAL.toString();
			currentType = NetworkType.getType(currentNetType);
			networkType.setSelectedValue(currentType);
			
			Double currentNetConf = ModelUtils.getConfidence(network);
			if (currentNetConf == null)
				throw new RuntimeException("Network doesn't appear to be a STRING network");
			currentConfidence = currentNetConf.floatValue();
			confidence.setValue(currentNetConf.floatValue());
	
		}
	}

	public void run(TaskMonitor monitor) {
		monitor.setTitle("Change confidence or type");
		
		if (network == null) {
			network = manager.getCurrentNetwork();
		}
		
		if (!ModelUtils.isCurrentDataVersion(network)) {
			monitor.showMessage(Level.ERROR,
					"Task cannot be performed. Network appears to be an old STRING network.");
			return;			
		}

		// Always set the currentType and confidence after the network is set
		String currentNetType = ModelUtils.getNetworkType(network); 
		if (currentNetType == null) {
			monitor.showMessage(Level.WARN, "The network appears to not have a network type. stringApp will assume it is a functional network.");
			currentNetType = NetworkType.FUNCTIONAL.toString();
		}
		currentType = NetworkType.getType(currentNetType);
		
		Double currentNetConf = ModelUtils.getConfidence(network);
		if (currentNetConf == null)
			throw new RuntimeException("Network doesn't appear to be a STRING network due to a missing confidence attribute.");
		currentConfidence = currentNetConf.floatValue();

		// First see if we've got a view
		if (netView == null) {
			Collection<CyNetworkView> views = 
			          manager.getService(CyNetworkViewManager.class).getNetworkViews(network);
			for (CyNetworkView view: views) {
				if (view.getRendererId().equals("org.cytoscape.ding")) {
					netView = view;
					break;
				}
			}
		}
		
		NetworkType newType = networkType.getSelectedValue();
		// Check if we change the type or only the confidence
		if (newType.equals(currentType) && confidence.getValue().floatValue() == currentConfidence) {
			// everything stays the same, just ignore
			return;
		} else if (newType.equals(currentType) && confidence.getValue() > currentConfidence) {
			monitor.setStatusMessage("Increased confidence: trimming edges");
			// convert confidence to an integer to avoid issues with number precision
			int newConfidence = (int)(confidence.getValue()*1000);
				// Yes, just trim the network
			List<CyEdge> removeEdges = new ArrayList<>();
			List<CyEdge> stringEdges = ModelUtils.getStringNetEdges(network);
			for (CyEdge edge: stringEdges) {
				// get score of the interaction and check if the edge should be removed or not
				Double score = network.getRow(edge).get(ColumnNames.SCORE, Double.class);					
				if (score != null && (int)(score*1000) < newConfidence) {
					removeEdges.add(edge);
				}
			}
			monitor.setStatusMessage("Removing "+removeEdges.size()+" edges");
			network.removeEdges(removeEdges);
			// And set the new value
			ModelUtils.setConfidence(network, (double)Math.round(confidence.getValue()*1000)/1000);
		} else {		
			// choose proper message for the user
			if (newType.equals(currentType) && confidence.getValue() < currentConfidence)
				monitor.setStatusMessage("Decreased confidence: fetching new edges");
			else if (!newType.equals(currentType))
				monitor.setStatusMessage("Changing network type to " + networkType.getSelectedValue().getAPIName());

			// We're changing the network type or confidence, so we need to get new edges and remove the old ones
			List<CyEdge> newEdges = new ArrayList<>();
			// Get all of the current nodes for our "existing" list
			String existing = ModelUtils.getExisting(network);
			// Get current database & confidence
			String database = ModelUtils.getDatabase(network);
			// Get species
			String species = ModelUtils.getNetSpecies(network);
			List<String> allSpecies = ModelUtils.getAllNetSpecies(network);
			if (allSpecies.size() > 0) {
				species = allSpecies.get(0);
				// TODO: [move improvement] maybe introduce a list attribute for network species instead of a string only attribute?
			} else if (species == null) {
				species = ModelUtils.getMostCommonNetSpecies(network);
				ModelUtils.setNetSpecies(network, species);
			}
			Species selSpecies = Species.getSpecies(species);
			
			Map<String, String> argsSTRINGDB = new HashMap<>();
			argsSTRINGDB.put("required_score", String.valueOf((int)(confidence.getValue()*1000)));
			argsSTRINGDB.put("network_type", newType.getAPIName());				
			argsSTRINGDB.put("identifiers", existing.trim());
			argsSTRINGDB.put("species", selSpecies.toString());
			argsSTRINGDB.put("caller_identity", StringManager.CallerIdentity);

			Map<String, String> argsJensenlab = new HashMap<>();			
			argsJensenlab.put("existing", existing.trim());
			argsJensenlab.put("score", confidence.getValue().toString());
			argsJensenlab.put("database", newType.getAPIName());
			
			JSONObject resultsSTRINGDB = null;
			JSONObject resultsJensenlab = null;
			if (Species.isViral(selSpecies) && !newType.isJensenlabSupported()) {
				monitor.showMessage(Level.ERROR, NetworkType.JENSENLAB_UNSUPPORTED_MESSAGE);
				return;
			}
			if (database.equals(Databases.STITCH.getAPIName()) || (database.equals(Databases.STRING.getAPIName()) && !Species.isViral(selSpecies))) {
				try {
					monitor.setStatusMessage("Fetching data from: "+manager.getStringNetworkURL());
					resultsSTRINGDB = HttpUtils.postJSON(manager.getStringNetworkURL(), argsSTRINGDB, manager);
				} catch (ConnectionException e) {
					monitor.showMessage(Level.WARN, "Network error: " + e.getMessage());
				}
				// Jensenlab has no regulatory networks, so we only get protein-protein edges from STRING-DB
				if (newType.isJensenlabSupported()) {
					try {
						monitor.setStatusMessage("Fetching data from: "+manager.getNetworkURL());
						resultsJensenlab = HttpUtils.postJSON(manager.getNetworkURL(), argsJensenlab, manager);
					} catch (ConnectionException e) {
						monitor.showMessage(Level.WARN, "Network error: " + e.getMessage());
					}
				}
			} else if (Species.isViral(selSpecies)) {
				try {
					monitor.setStatusMessage("Fetching data from: "+manager.getNetworkURL());
					resultsJensenlab = HttpUtils.postJSON(manager.getNetworkURL(), argsJensenlab, manager);
				} catch (ConnectionException e) {
					monitor.showMessage(Level.WARN, "Network error: " + e.getMessage());
				}
			} else if (database.equals(Databases.STRINGDB.getAPIName())) {
				try {
				monitor.setStatusMessage("Fetching data from: "+manager.getStringNetworkURL());
				resultsSTRINGDB = HttpUtils.postJSON(manager.getStringNetworkURL(), argsSTRINGDB, manager);
				} catch (ConnectionException e) {
					monitor.showMessage(Level.WARN, "Network error: " + e.getMessage());
				}
			} else {
			}
	
			if (resultsJensenlab == null && resultsSTRINGDB == null) {
				return;
			}
			
			// remove old edges
			List<CyEdge> removeEdges = ModelUtils.getStringNetEdges(network);
			monitor.setStatusMessage("Removing " + removeEdges.size() + " edges from the network");
			network.removeEdges(removeEdges);

			// newEdges keeps growing, so remember its size to report the edges added by each source
			int countNewEdges = 0;
			// add new edges from Jensenlab
			// TODO: [bug] Expand network and change confidence return different set of edges for cross-species networks
			if (resultsJensenlab != null) {
				JSONUtils.augmentNetworkFromJSON(manager.getStringNetwork(network), network, newEdges, resultsJensenlab, null, database, newType.getAPIName());
				monitor.setStatusMessage("Added " + (newEdges.size() - countNewEdges) + " edges from Jensenlab");
				countNewEdges = newEdges.size();
			}
			// add new edges from STRING-DB for the first found species
			if (resultsSTRINGDB != null) {
				JSONUtils.augmentNetworkFromJSON(manager.getStringNetwork(network), network, newEdges, resultsSTRINGDB, null, Databases.STRINGDB.getAPIName(), newType.getAPIName());
				monitor.setStatusMessage("Added " + (newEdges.size() - countNewEdges) + " edges from STRING-DB");
				countNewEdges = newEdges.size();
			}
			// add new edges from STRING-DB for the remaining species if there is more than one species in the network
			for (int i=1; i < allSpecies.size(); i++) {
				if (Species.isViral(Species.getSpecies(allSpecies.get(i))))
					continue;
				argsSTRINGDB.put("species", allSpecies.get(i));
				argsSTRINGDB.put("identifiers", ModelUtils.getExisting(network, allSpecies.get(i)).trim());
				argsSTRINGDB.put("caller_identity", StringManager.CallerIdentity);
				
				resultsSTRINGDB = null;
				try {
					resultsSTRINGDB = HttpUtils.postJSON(manager.getStringNetworkURL(), argsSTRINGDB, manager);
				} catch (ConnectionException e) {
					monitor.showMessage(Level.ERROR, "Network error: " + e.getMessage());
				}
				if (resultsSTRINGDB != null) {
					JSONUtils.augmentNetworkFromJSON(manager.getStringNetwork(network), network, newEdges, resultsSTRINGDB, null, Databases.STRINGDB.getAPIName(), newType.getAPIName());
					monitor.setStatusMessage("Added " + (newEdges.size() - countNewEdges) + " edges from STRING-DB");
					countNewEdges = newEdges.size();
				}
			}

			// For a layered network built from a pure STRING-DB (protein) network, overlay the
			// physical and regulatory layers on top of the functional edges we just (re)added.
			// Mixed STITCH/compound networks don't get the overlay, since physical/regulatory
			// annotations only apply to protein-protein edges.
			if (newType.equals(NetworkType.LAYERED) && database.equals(Databases.STRINGDB.getAPIName())) {
				newEdges.addAll(LayeredNetworkUtils.applyOverlays(manager, network, selSpecies, existing.trim(),
						(int)(confidence.getValue()*1000), monitor));
			}

			// the old edges were removed before any new ones were created, so newEdges only holds new edges
			monitor.setStatusMessage(newEdges.size() + " edges added to the network");

			// change network attributes
			ModelUtils.setConfidence(network, (double)Math.round(confidence.getValue()*1000)/1000);
			ModelUtils.setNetworkType(network, networkType.getSelectedValue().toString());
			
			// change network name when the type changes, e.g. "STRING network (physical) - query"
			if (!newType.equals(currentType)) {
				monitor.setStatusMessage("Updating network name");
				String newName = getNetworkNameForType(manager.getNetworkName(network), newType);
				network.getRow(network).set(CyNetwork.NAME, manager.adaptNetworkName(newName, network));
			}

			// If we have a view, re-apply the style and layout
			if (netView != null) {
				ViewUtils.updateEdgeStyle(manager, netView, newEdges);
				netView.updateView();
			}
		}

		// reset filters in the results panel
		manager.reinitResultsPanel(network);
	}

	@ProvidesTitle
	public String getTitle() {
		return "Change Network Confidence or Type";
	}

	@Override
	@SuppressWarnings("unchecked")
	public <R> R getResults(Class<? extends R> clzz) {
		if (clzz.equals(String.class)) {
			return (R)"";
		} else if (clzz.equals(JSONResult.class)) {
			JSONResult res = () -> {
				return "{}";
			};
			return (R)res;
		}
		return null;
	}

	@Override
	public List<Class<?>> getResultClasses() {
		return Arrays.asList(JSONResult.class, String.class);
	}

	/**
	 * Remove any "(physical)", "(regulatory)" or "(layered)" addon from the network name and
	 * add the one for the new type right after the "STRING network" or "STITCH network" prefix.
	 */
	static String getNetworkNameForType(String currentName, NetworkType newType) {
		String newName = currentName.replaceAll(ModelUtils.DEFAULT_NAME_ADDON_PHYSICAL_REGEXP, "")
		                            .replaceAll(ModelUtils.DEFAULT_NAME_ADDON_REGULATORY_REGEXP, "")
		                            .replaceAll(ModelUtils.DEFAULT_NAME_ADDON_LAYERED_REGEXP, "");
		String addon = null;
		if (newType.equals(NetworkType.PHYSICAL))
			addon = ModelUtils.DEFAULT_NAME_ADDON_PHYSICAL;
		else if (newType.equals(NetworkType.REGULATORY))
			addon = ModelUtils.DEFAULT_NAME_ADDON_REGULATORY;
		else if (newType.equals(NetworkType.LAYERED))
			addon = ModelUtils.DEFAULT_NAME_ADDON_LAYERED;
		if (addon == null)
			return newName;
		for (String prefix: new String[] {ModelUtils.DEFAULT_NAME_STRING, ModelUtils.DEFAULT_NAME_STITCH}) {
			if (newName.startsWith(prefix))
				return prefix + " " + addon + newName.substring(prefix.length());
		}
		return newName;
	}
}
