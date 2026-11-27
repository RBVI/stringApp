package edu.ucsf.rbvi.stringApp.internal.utils;

import java.awt.Color;
import java.awt.Paint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.cytoscape.application.CyApplicationManager;
import org.cytoscape.model.CyEdge;
import org.cytoscape.model.CyNetwork;
import org.cytoscape.model.CyNode;
import org.cytoscape.model.CyTable;
import org.cytoscape.view.model.CyNetworkView;
import org.cytoscape.view.model.CyNetworkViewManager;
import org.cytoscape.view.model.View;
import org.cytoscape.view.model.VisualLexicon;
import org.cytoscape.view.model.VisualProperty;
import org.cytoscape.view.presentation.RenderingEngineManager;
import org.cytoscape.view.presentation.customgraphics.CyCustomGraphics;
import org.cytoscape.view.presentation.property.BasicVisualLexicon;
import org.cytoscape.view.presentation.property.ArrowShapeVisualProperty;
import org.cytoscape.view.presentation.property.LineTypeVisualProperty;
import org.cytoscape.view.presentation.property.NodeShapeVisualProperty;
import org.cytoscape.view.presentation.property.values.ArrowShape;
import org.cytoscape.view.presentation.property.values.LineType;
import org.cytoscape.view.presentation.property.values.NodeShape;
import org.cytoscape.view.vizmap.VisualMappingFunction;
import org.cytoscape.view.vizmap.VisualMappingFunctionFactory;
import org.cytoscape.view.vizmap.VisualMappingManager;
import org.cytoscape.view.vizmap.VisualPropertyDependency;
import org.cytoscape.view.vizmap.VisualStyle;
import org.cytoscape.view.vizmap.VisualStyleFactory;
import org.cytoscape.view.vizmap.mappings.BoundaryRangeValues;
import org.cytoscape.view.vizmap.mappings.ContinuousMapping;
import org.cytoscape.view.vizmap.mappings.DiscreteMapping;
import org.cytoscape.view.vizmap.mappings.PassthroughMapping;

import edu.ucsf.rbvi.stringApp.internal.model.EnrichmentTerm;
import edu.ucsf.rbvi.stringApp.internal.model.StringManager;
import edu.ucsf.rbvi.stringApp.internal.model.ChartType;

/**
 * Static helper methods for applying stringApp's visual styles to a network view:
 * building and updating the STRING/STITCH visual styles and organism color mappings,
 * and constructing the chart-based custom graphics (pie/circos charts) used to display
 * enrichment results on nodes.
 */
public class ViewUtils {
	public static String STYLE_NAME_SIMPLE = "STRING";
	public static String STYLE_NAME = "STRING style";
	public static String STYLE_NAME_NAMESPACES = "STRING style v1.5";
	public static String STYLE_NAME_ORG = "Organism STRING style";
	public static String STYLE_NAME_ORG_NAMESPACES = "Organism STRING style v1.5";
	public static String STYLE_ORG = "Organism ";

	// Edge colors as drawn by STRING 12.5
	public static final Color DEFAULT_EDGE_COLOR = new Color(31,41,74);
	public static final Color REGULATION_POSITIVE_COLOR = new Color(0,145,75);
	public static final Color REGULATION_NEGATIVE_COLOR = new Color(185,45,45);
	// Default edge color before the STRING 12.5 colors
	private static final Color OLD_DEFAULT_EDGE_COLOR = new Color(31,41,61);

	public static List<String> organismColors =Arrays.asList("#BA5E5E", "#76A3A3", "#A8A86F", "#7676A3", "#76A376", "#A86FA8");
	
	// Our chart strings
	static String PIE_CHART = "piechart: attributelist=\"enrichmentTermsIntegers\" showlabels=\"false\" colorlist=\"";
	static String CIRCOS_CHART = "circoschart: firstarc=1.0 arcwidth=0.4 attributelist=\"enrichmentTermsIntegers\" showlabels=\"false\" colorlist=\"";
	static String CIRCOS_CHART2 = "circoschart: borderwidth=0 firstarc=1.0 arcwidth=0.4 attributelist=\"enrichmentTermsIntegers\" showlabels=\"false\" colorlist=\"";

	public static CyNetworkView styleNetwork(StringManager manager, CyNetwork network,
	                                         CyNetworkView netView) {
		boolean useStitch = false;
		if (network.getDefaultNodeTable().getColumn(ColumnNames.TYPE) != null)
			useStitch = true;
		VisualStyle stringStyle = createStyle(manager, network, useStitch);
		addRegulationArrowMapping(manager, stringStyle);
		addPhysicalInteractionMapping(manager, stringStyle);

		if (manager.showStringColors())
			updateColorMap(manager, stringStyle, network);
		updateEnhancedLabels(manager, stringStyle, network, manager.showEnhancedLabels());
		updateNodeStyle(manager, stringStyle, network, (manager.showFlatNodeDesign() | manager.showGlassBallEffect()));
		
		VisualMappingManager vmm = manager.getService(VisualMappingManager.class);
		vmm.setCurrentVisualStyle(stringStyle);

		if (netView != null) {
			vmm.setVisualStyle(stringStyle, netView);
			manager.getService(CyNetworkViewManager.class).addNetworkView(netView);
			manager.getService(CyApplicationManager.class).setCurrentNetworkView(netView);
		}
		
		return netView;
	}

	public static void reapplyStyle(StringManager manager, CyNetworkView view) {
		VisualMappingManager vmm = manager.getService(VisualMappingManager.class);
		VisualStyle style = vmm.getVisualStyle(view);
		style.apply(view);
	}

	public static void updateNodeStyle(StringManager manager, 
	                                   CyNetworkView view, List<CyNode> nodes) {
		VisualMappingManager vmm = manager.getService(VisualMappingManager.class);
		VisualStyle style = vmm.getVisualStyle(view);
		for (CyNode node: nodes) {
			if (view.getNodeView(node) != null)
				style.apply(view.getModel().getRow(node), view.getNodeView(node));
		}
	}

	public static void updateEdgeStyle(StringManager manager, CyNetworkView view, List<CyEdge> edges) {
		VisualMappingManager vmm = manager.getService(VisualMappingManager.class);
		VisualStyle style = vmm.getVisualStyle(view);
		// Styles created before regulatory/layered networks existed don't have these mappings yet
		addRegulationArrowMapping(manager, style);
		addPhysicalInteractionMapping(manager, style);
		for (CyEdge edge: edges) {
			if (view.getEdgeView(edge) != null)
			style.apply(view.getModel().getRow(edge), view.getEdgeView(edge));
		}
	}

	public static VisualStyle createStyle(StringManager manager, CyNetwork network, boolean useStitch) {
		String styleName = getStyleName(manager, network);

		VisualMappingManager vmm = manager.getService(VisualMappingManager.class);
		for (VisualStyle style: vmm.getAllVisualStyles()) {
			if (style.getTitle().equals(styleName)) {
				return style;
			}
		}

		VisualStyleFactory vsf = manager.getService(VisualStyleFactory.class);

		VisualStyle stringStyle = vsf.createVisualStyle(vmm.getCurrentVisualStyle());
		stringStyle.setTitle(styleName);

		// Set the default node size
		stringStyle.setDefaultValue(BasicVisualLexicon.NODE_WIDTH, 45.0);
		stringStyle.setDefaultValue(BasicVisualLexicon.NODE_HEIGHT, 45.0);

		// Set the shape to an ellipse
		stringStyle.setDefaultValue(BasicVisualLexicon.NODE_SHAPE, NodeShapeVisualProperty.ELLIPSE);

		// And set the color to white
		stringStyle.setDefaultValue(BasicVisualLexicon.NODE_FILL_COLOR, Color.LIGHT_GRAY);

		// And set the edge color to the dark blue STRING uses
		stringStyle.setDefaultValue(BasicVisualLexicon.EDGE_STROKE_UNSELECTED_PAINT, DEFAULT_EDGE_COLOR);

		// And set the label color to black
		stringStyle.setDefaultValue(BasicVisualLexicon.NODE_LABEL_COLOR, Color.BLACK);

		// And set the node border width to zero
		stringStyle.setDefaultValue(BasicVisualLexicon.NODE_BORDER_WIDTH, 0.0);

		// And set the label color to black
		stringStyle.setDefaultValue(BasicVisualLexicon.NODE_LABEL_FONT_SIZE, 10);

		// Lock node width and height
		for(VisualPropertyDependency<?> vpd: stringStyle.getAllVisualPropertyDependencies()) {
			if (vpd.getIdString().equals("nodeSizeLocked"))
				vpd.setDependency(false);
		}

		// Get all of the factories we'll need
		VisualMappingFunctionFactory continuousFactory = 
		                 manager.getService(VisualMappingFunctionFactory.class, "(mapping.type=continuous)");
		VisualMappingFunctionFactory discreteFactory = 
	                 manager.getService(VisualMappingFunctionFactory.class, "(mapping.type=discrete)");
		VisualMappingFunctionFactory passthroughFactory = 
		                 manager.getService(VisualMappingFunctionFactory.class, "(mapping.type=passthrough)");
		VisualLexicon lex = manager.getService(RenderingEngineManager.class).getDefaultVisualLexicon();

		// Set up the passthrough mapping for the glass style
		{
			VisualProperty customGraphics = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_1");
			PassthroughMapping pMapping = 
				(PassthroughMapping) passthroughFactory.createVisualMappingFunction(ColumnNames.STYLE, 
				                                                                    String.class, customGraphics);
			stringStyle.addVisualMappingFunction(pMapping);
		}

		// Set colors for edges based on the edge type

		// Set the edge width to be dependent on the total score
		{
			ContinuousMapping<Double,Double> cMapping = 
				(ContinuousMapping) continuousFactory.createVisualMappingFunction(ColumnNames.SCORE, Double.class, 
				                                                                  BasicVisualLexicon.EDGE_WIDTH);
			cMapping.addPoint(0.2, new BoundaryRangeValues<Double>(0.8,0.8,0.8));
			cMapping.addPoint(0.5, new BoundaryRangeValues<Double>(2.0,2.0,2.0));
			cMapping.addPoint(1.0, new BoundaryRangeValues<Double>(4.0,4.0,4.0));
			stringStyle.addVisualMappingFunction(cMapping);
		}

		{
			ContinuousMapping<Double,Integer> cMapping = 
				(ContinuousMapping) continuousFactory.createVisualMappingFunction(ColumnNames.SCORE, Double.class, 
				                                                                  BasicVisualLexicon.EDGE_TRANSPARENCY);
			cMapping.addPoint(0.2, new BoundaryRangeValues<Integer>(34,34,34));
			cMapping.addPoint(0.5, new BoundaryRangeValues<Integer>(85,85,85));
			cMapping.addPoint(1.0, new BoundaryRangeValues<Integer>(170,170,170));
			stringStyle.addVisualMappingFunction(cMapping);
		}


		// If we have enhancedGrahpics loaded, automatically use it

		// Set up all of our special mappings if we have a stitch network
		if (useStitch) {

			// Increase our font size to 12pt
			stringStyle.setDefaultValue(BasicVisualLexicon.NODE_LABEL_FONT_SIZE, 12);

			// Set the node to be transparent if it's a compound.  We
			// need to do this because Cytoscape doesn't have a "pill" shape
			{
				DiscreteMapping<String,Integer> dMapping = 
					(DiscreteMapping) discreteFactory.createVisualMappingFunction(ColumnNames.TYPE, String.class, 
												   	                                            BasicVisualLexicon.NODE_TRANSPARENCY);
				dMapping.putMapValue("compound", 0);
				dMapping.putMapValue("protein", 255);
				stringStyle.addVisualMappingFunction(dMapping);
			}

			// Set the appropriate width
			{
				DiscreteMapping<String,Double> dMapping = 
					(DiscreteMapping) discreteFactory.createVisualMappingFunction(ColumnNames.TYPE, String.class, 
											   	                                            BasicVisualLexicon.NODE_WIDTH);
				dMapping.putMapValue("compound", 100.0);
				dMapping.putMapValue("protein", 50.0);
				dMapping.putMapValue("protein group", 70.0);
				stringStyle.addVisualMappingFunction(dMapping);
			}

			// Set the appropriate height
			{
				DiscreteMapping<String,Double> dMapping = 
					(DiscreteMapping) discreteFactory.createVisualMappingFunction(ColumnNames.TYPE, String.class, 
											   	                                            BasicVisualLexicon.NODE_HEIGHT);
				dMapping.putMapValue("compound", 40.0);
				dMapping.putMapValue("protein", 50.0);
				dMapping.putMapValue("protein group", 70.0);
				stringStyle.addVisualMappingFunction(dMapping);
			}

			// Set the appropriate shape
			{
				DiscreteMapping<String,NodeShape> dMapping = 
					(DiscreteMapping) discreteFactory.createVisualMappingFunction(ColumnNames.TYPE, String.class, 
											   	                                            BasicVisualLexicon.NODE_SHAPE);
				dMapping.putMapValue("compound", NodeShapeVisualProperty.ROUND_RECTANGLE);
				dMapping.putMapValue("protein", NodeShapeVisualProperty.ELLIPSE);
				stringStyle.addVisualMappingFunction(dMapping);
			}

			// TODO: Set the label position
			// We need to export ObjectPosition in the API in order to be able to do this, unfortunately

			// Set up a passthrough for chemViz
			{
				VisualProperty customGraphics = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_2");
				PassthroughMapping pMapping = 
					(PassthroughMapping) passthroughFactory.createVisualMappingFunction(ColumnNames.CV_STYLE, 
					                                                                    String.class, customGraphics);
				stringStyle.addVisualMappingFunction(pMapping);
			}

			// Set colors for edges based on the edge type

			// Now, set colors for edges based on the edge type
		}

		vmm.addVisualStyle(stringStyle);
		return stringStyle;
	}

	/**
	 * Bring a STRING style created by an earlier version up to date: switch the default edge
	 * color to the new one if it is still the old default (a color the user picked is kept)
	 * and add the regulatory edge mappings.
	 */
	public static void updateEdgeDefaults(StringManager manager, VisualStyle style) {
		if (style == null)
			return;
		if (OLD_DEFAULT_EDGE_COLOR.equals(style.getDefaultValue(BasicVisualLexicon.EDGE_STROKE_UNSELECTED_PAINT)))
			style.setDefaultValue(BasicVisualLexicon.EDGE_STROKE_UNSELECTED_PAINT, DEFAULT_EDGE_COLOR);
		addRegulationArrowMapping(manager, style);
	}

	/**
	 * Draw regulatory edges the way STRING does, based on the sign of the regulation: green
	 * with an open arrowhead for positive, red with a T-bar for negative and the default edge
	 * color with a filled arrowhead when the sign is unknown. Edges without a sign (functional
	 * and physical networks) keep the defaults (default edge color, no arrow).
	 * Existing mappings are kept, except for the arrow mapping of earlier 2.3.0 builds, which
	 * used a filled arrow for positive regulation and is replaced.
	 */
	public static void addRegulationArrowMapping(StringManager manager, VisualStyle style) {
		if (style == null)
			return;
		VisualMappingFunctionFactory discreteFactory =
				manager.getService(VisualMappingFunctionFactory.class, "(mapping.type=discrete)");

		VisualMappingFunction<?, ArrowShape> oldArrows = style.getVisualMappingFunction(BasicVisualLexicon.EDGE_TARGET_ARROW_SHAPE);
		if (oldArrows instanceof DiscreteMapping
				&& ColumnNames.REGULATION_SIGN.equals(oldArrows.getMappingColumnName())
				&& ArrowShapeVisualProperty.DELTA.equals(((DiscreteMapping<String, ArrowShape>)oldArrows).getMapValue("positive")))
			style.removeVisualMappingFunction(BasicVisualLexicon.EDGE_TARGET_ARROW_SHAPE);

		Map<String, ArrowShape> shapes = new HashMap<>();
		shapes.put("positive", ArrowShapeVisualProperty.OPEN_DELTA);
		shapes.put("negative", ArrowShapeVisualProperty.T);
		shapes.put("unknown", ArrowShapeVisualProperty.DELTA);
		addRegulationSignMapping(discreteFactory, style, BasicVisualLexicon.EDGE_TARGET_ARROW_SHAPE, shapes);

		Map<String, Paint> colors = new HashMap<>();
		colors.put("positive", REGULATION_POSITIVE_COLOR);
		colors.put("negative", REGULATION_NEGATIVE_COLOR);
		colors.put("unknown", DEFAULT_EDGE_COLOR);
		addRegulationSignMapping(discreteFactory, style, BasicVisualLexicon.EDGE_STROKE_UNSELECTED_PAINT, colors);
		addRegulationSignMapping(discreteFactory, style, BasicVisualLexicon.EDGE_TARGET_ARROW_UNSELECTED_PAINT, colors);
	}

	private static <V> void addRegulationSignMapping(VisualMappingFunctionFactory discreteFactory, VisualStyle style,
	                                                 VisualProperty<V> vp, Map<String, ? extends V> values) {
		if (style.getVisualMappingFunction(vp) != null)
			return; // already mapped, by us or by the user
		DiscreteMapping<String,V> dMapping =
				(DiscreteMapping<String,V>) discreteFactory.createVisualMappingFunction(ColumnNames.REGULATION_SIGN, String.class, vp);
		dMapping.putAll(values);
		style.addVisualMappingFunction(dMapping);
	}

	/**
	 * Draw edges that are also present in the physical subnetwork of a layered network with a
	 * dashed line, so the physical overlay is visually distinct from the (solid) functional-only
	 * edges. Edges without the flag (any network that isn't layered) keep the default solid line.
	 */
	public static void addPhysicalInteractionMapping(StringManager manager, VisualStyle style) {
		if (style == null || style.getVisualMappingFunction(BasicVisualLexicon.EDGE_LINE_TYPE) != null)
			return;
		VisualMappingFunctionFactory discreteFactory =
				manager.getService(VisualMappingFunctionFactory.class, "(mapping.type=discrete)");
		DiscreteMapping<Boolean,LineType> dMapping =
				(DiscreteMapping) discreteFactory.createVisualMappingFunction(ColumnNames.PHYSICAL_INTERACTION, Boolean.class,
				                                                              BasicVisualLexicon.EDGE_LINE_TYPE);
		dMapping.putMapValue(Boolean.TRUE, LineTypeVisualProperty.LONG_DASH);
		style.addVisualMappingFunction(dMapping);
	}

	public static void updateChemVizPassthrough(StringManager manager, CyNetworkView view, boolean show) {
		VisualStyle stringStyle = getStyle(manager, view);

		VisualMappingFunctionFactory passthroughFactory = 
            manager.getService(VisualMappingFunctionFactory.class, "(mapping.type=passthrough)");
		VisualLexicon lex = manager.getService(RenderingEngineManager.class).getDefaultVisualLexicon();

		if (show && manager.haveChemViz()) {
			VisualProperty customGraphics = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_2");
			PassthroughMapping pMapping = 
				(PassthroughMapping) passthroughFactory.createVisualMappingFunction(ColumnNames.CV_STYLE, 
				                                                                    String.class, customGraphics);
			stringStyle.addVisualMappingFunction(pMapping);
		} else {
			stringStyle
					.removeVisualMappingFunction(lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_2"));
		}
	}

	public static void updateEnhancedLabels(StringManager manager, VisualStyle stringStyle, 
	                                        CyNetwork net, boolean show) {

		boolean useStitch = false;
		if (net.getDefaultNodeTable().getColumn(ColumnNames.TYPE) != null)
		 	useStitch = true;

		VisualMappingFunctionFactory discreteFactory = 
            manager.getService(VisualMappingFunctionFactory.class, "(mapping.type=discrete)");
		VisualMappingFunctionFactory passthroughFactory = 
            manager.getService(VisualMappingFunctionFactory.class, "(mapping.type=passthrough)");
		VisualLexicon lex = manager.getService(RenderingEngineManager.class).getDefaultVisualLexicon();
		// Set up the passthrough mapping for the label
		if (show && manager.haveEnhancedGraphics()) {
			{
				VisualProperty customGraphics = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_3");
				PassthroughMapping pMapping = 
					(PassthroughMapping) passthroughFactory.createVisualMappingFunction(ColumnNames.ELABEL_STYLE, 
					                                                                    String.class, customGraphics);
				stringStyle.addVisualMappingFunction(pMapping);
			}
	
			// Set up our labels to be in the upper right quadrant
	
			// Finally, disable the "standard" label passthrough and position
			{
				stringStyle.removeVisualMappingFunction(BasicVisualLexicon.NODE_LABEL);
			}
		} else {
			stringStyle
					.removeVisualMappingFunction(lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_3"));
			// stringStyle.removeVisualMappingFunction(

			{
				PassthroughMapping pMapping = (PassthroughMapping) passthroughFactory
						.createVisualMappingFunction(ColumnNames.DISPLAY, String.class,
								BasicVisualLexicon.NODE_LABEL);
				stringStyle.addVisualMappingFunction(pMapping);
			}
			
		}
	}

	public static void updateNodeStyle(StringManager manager, VisualStyle stringStyle, 
            CyNetwork net, boolean show) {

		VisualMappingFunctionFactory passthroughFactory = manager
				.getService(VisualMappingFunctionFactory.class, "(mapping.type=passthrough)");
		VisualLexicon lex = manager.getService(RenderingEngineManager.class)
				.getDefaultVisualLexicon();
		
		// Set up the passthrough mapping for the glass ball effect
		if (show) {
			{
				VisualProperty customGraphics = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_1");
				PassthroughMapping pMapping = 
					(PassthroughMapping) passthroughFactory.createVisualMappingFunction(ColumnNames.STYLE, 
					                                                                    String.class, customGraphics);
				stringStyle.addVisualMappingFunction(pMapping);
			}

		} else {
			stringStyle
					.removeVisualMappingFunction(lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_1"));
			stringStyle.removeVisualMappingFunction(
					lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_POSITION_1"));
		}
	}

	private static void updateColorMap(StringManager manager, VisualStyle style, CyNetwork network) {
		// Build the color list
		DiscreteMapping<String,Color> dMapping = getStringNodeColorMapping(manager, network);		
		style.addVisualMappingFunction(dMapping);
	}
	
	private static DiscreteMapping<String, Color> getStringNodeColorMapping(StringManager manager,
			CyNetwork network) {
		VisualMappingFunctionFactory discreteFactory = manager
				.getService(VisualMappingFunctionFactory.class, "(mapping.type=discrete)");
		if(discreteFactory == null) {
			return null;
		}
		
		DiscreteMapping<String, Color> dMapping = (DiscreteMapping) discreteFactory
				.createVisualMappingFunction(CyNetwork.NAME, String.class,
						BasicVisualLexicon.NODE_FILL_COLOR);
		
		// Set the node colors around the color wheel
		float h = 0.0f;
		float s = 0.7f;
		float stepSize = 1.0f/(float)network.getNodeCount();
		// TODO: Instead of getting the node list, get a list sorted the same way as in STRING and start with h = 1.0 to start with red color
		for (CyNode node: network.getNodeList()) {
			Color c = Color.getHSBColor(h, s, 0.9f);
			h += stepSize;
			if (s == 0.7f)
				s = 0.4f;
			else
				s = 0.7f;
			String name = network.getRow(node).get(CyNetwork.NAME, String.class);
			dMapping.putMapValue(name, c);
		}
		
		return dMapping;
	}
	
	private static void updateColorMapHost(StringManager manager, VisualStyle style, CyNetworkView view, List<String> originalSpiecesList) {
		VisualMappingFunctionFactory discreteFactory = manager
				.getService(VisualMappingFunctionFactory.class, "(mapping.type=discrete)");

		// get previous mapping
		if (style.getVisualMappingFunction(BasicVisualLexicon.NODE_FILL_COLOR) instanceof DiscreteMapping) {
			DiscreteMapping<String, Color> dMapping = (DiscreteMapping) style
					.getVisualMappingFunction(BasicVisualLexicon.NODE_FILL_COLOR);
	
			// get network species
			List<String> species = ModelUtils.getAllNetSpecies(view.getModel());
	
			// save previous color mapping
			Map<String, Color> mapValues = new HashMap<String, Color>();
			if (dMapping != null) {
				Map<String, Color> mappedValues = dMapping.getAll();
				for (String spKey : mappedValues.keySet()) {
					if (species.contains(spKey)) {
						mapValues.put(spKey, mappedValues.get(spKey));
					}
				}
				style.removeVisualMappingFunction(BasicVisualLexicon.NODE_FILL_COLOR);
			} 
			
			// make the new mapping after removing the old one
			dMapping = (DiscreteMapping) discreteFactory.createVisualMappingFunction(
					ColumnNames.SPECIES, String.class, BasicVisualLexicon.NODE_FILL_COLOR);
			if (mapValues.size() == 0) {
				dMapping.putMapValue(originalSpiecesList.get(0), Color.decode(organismColors.get(0)));
				dMapping.putMapValue(originalSpiecesList.get(1), Color.decode(organismColors.get(1)));
			} else {
				int colorNumber = mapValues.size();
				// Set the species colors
				for (String sp : species) {
					if (mapValues.containsKey(sp)) {
						dMapping.putMapValue(sp, mapValues.get(sp));
					} else if (colorNumber < 6){
						dMapping.putMapValue(sp, Color.decode(organismColors.get(colorNumber)));
					} else {
						dMapping.putMapValue(sp, getRandomColor());
					}
				}			
			}
			
			style.addVisualMappingFunction(dMapping);
			style.apply(view);
		}
	}

	public static Color getRandomColor() {
		Random rand = new Random();
		float r = rand.nextFloat();
		float g = rand.nextFloat();
		float b = rand.nextFloat();
		return new Color(r, g, b);
	}
	
	public static void updateNodeColors(StringManager manager, CyNetwork net, CyNetworkView view,
			List<String> speciesList) {
		VisualMappingManager vmm = manager.getService(VisualMappingManager.class);

		VisualStyle style = null;
	 	if (view != null)
			style	= vmm.getVisualStyle(view);
		else {
			String styleName = getStyleName(manager, net);
			for (VisualStyle s: vmm.getAllVisualStyles()) {
				if (s.getTitle().equals(styleName)) {
					style = s;
					break;
				}
			}
		}

		// Worst case -- can't find a style, so er just bail
		if (style == null)
			return;

		// TODO: [N] Is this the right way to do it? 
		// Why do we need this?
		if (!style.getTitle().startsWith(STYLE_NAME_SIMPLE)) {
			VisualStyleFactory vsf = manager.getService(VisualStyleFactory.class);

			VisualStyle stringStyle = vsf.createVisualStyle(vmm.getCurrentVisualStyle());
			stringStyle.setTitle(STYLE_NAME_SIMPLE + style.getTitle());
			vmm.addVisualStyle(stringStyle);
			style = stringStyle;
		}

		updateColorMapHost(manager, style, view, speciesList);

		if (view != null) {
			vmm.setVisualStyle(style, view);
			style.apply(view);
		}
		vmm.setCurrentVisualStyle(style);
	}

	public static void updatePieCharts(StringManager manager, VisualStyle stringStyle,
			CyNetwork net, boolean show) {

		VisualMappingFunctionFactory passthroughFactory = manager
				.getService(VisualMappingFunctionFactory.class, "(mapping.type=passthrough)");
		VisualLexicon lex = manager.getService(RenderingEngineManager.class)
				.getDefaultVisualLexicon();
		// Set up the passthrough mapping for the label
		if (show) {
			{
				VisualProperty customGraphics = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_4");
				PassthroughMapping pMapping = (PassthroughMapping) passthroughFactory
						.createVisualMappingFunction(EnrichmentTerm.colEnrichmentPassthrough, String.class,
								customGraphics);
				stringStyle.addVisualMappingFunction(pMapping);
			}
		} else {
			stringStyle
					.removeVisualMappingFunction(lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_4"));

			// Restore the glass ball, if appropriate
			if (manager.showGlassBallEffect()) {
				CyNetworkView netView = manager.getCurrentNetworkView();
				VisualMappingManager vmm = manager.getService(VisualMappingManager.class);
				ViewUtils.updateNodeStyle(manager, vmm.getVisualStyle(netView), net, true);
			}
		}
	}
	
	public static void drawCharts(StringManager manager, 
	                              Map<EnrichmentTerm, String> selectedTerms, 
																ChartType type) {
		CyNetwork network = manager.getCurrentNetwork();
		if (network == null || selectedTerms.size() == 0)
			return;

		CyTable nodeTable = network.getDefaultNodeTable();
		createColumns(nodeTable);

		List<String> colorList = getColorList(selectedTerms);
		List<String> shownTermNames = getTermNames(network, nodeTable, selectedTerms);

		for (CyNode node: network.getNodeList()) {
			List<Integer> nodeTermsIntegers = 
							nodeTable.getRow(node.getSUID()).getList(EnrichmentTerm.colEnrichmentTermsIntegers,Integer.class);
			String nodeColor = nodeColors(colorList, nodeTermsIntegers, type);
			nodeTable.getRow(node.getSUID()).set(EnrichmentTerm.colEnrichmentPassthrough, nodeColor);
			nodeTable.getRow(node.getSUID()).set(EnrichmentTerm.colEnrichmentTermsIntegers, nodeTermsIntegers);
		}

		VisualMappingManager vmm = manager.getService(VisualMappingManager.class);
		CyNetworkView netView = manager.getCurrentNetworkView();
		if (netView != null) {
			ViewUtils.updatePieCharts(manager, vmm.getVisualStyle(netView), network, true);

			// Don't override the user if they have specifically disabled the glass ball effect
			if (manager.showGlassBallEffect() && vmm.getVisualStyle(netView).getTitle().startsWith(ViewUtils.STYLE_NAME_SIMPLE)) {
				if (ChartType.PIE.equals(type) || ChartType.SPLIT_PIE.equals(type)) {
					ViewUtils.updateNodeStyle(manager, vmm.getVisualStyle(netView), network, false);
				} else {
					ViewUtils.updateNodeStyle(manager, vmm.getVisualStyle(netView), network, true);
				}
			}
			netView.updateView();
		}		
		// save in network table
		CyTable netTable = network.getDefaultNetworkTable();
		ModelUtils.createListColumnIfNeeded(netTable, String.class, ColumnNames.NET_ENRICHMENT_VISTEMRS);
		netTable.getRow(network.getSUID()).set(ColumnNames.NET_ENRICHMENT_VISTEMRS, shownTermNames);
		
		ModelUtils.createListColumnIfNeeded(netTable, String.class, ColumnNames.NET_ENRICHMENT_VISCOLORS);
		netTable.getRow(network.getSUID()).set(ColumnNames.NET_ENRICHMENT_VISCOLORS, colorList);
	}

	private static void createColumns(CyTable nodeTable) {
		// replace columns
		ModelUtils.replaceListColumnIfNeeded(nodeTable, String.class,
				EnrichmentTerm.colEnrichmentTermsNames);
		ModelUtils.replaceListColumnIfNeeded(nodeTable, Integer.class,
				EnrichmentTerm.colEnrichmentTermsIntegers);
		ModelUtils.replaceColumnIfNeeded(nodeTable, String.class,
				EnrichmentTerm.colEnrichmentPassthrough);
	}

	public static void highlight(StringManager manager, CyNetworkView view, List<CyNode> nodes) {
		CyNetwork net = view.getModel();

		List<CyEdge> edgeList = new ArrayList<CyEdge>();
		List<CyNode> nodeList = new ArrayList<CyNode>();
	 	for (CyNode node: nodes) {
			edgeList.addAll(net.getAdjacentEdgeList(node, CyEdge.Type.ANY));
			nodeList.addAll(net.getNeighborList(node, CyEdge.Type.ANY));
		}


		VisualLexicon lex = manager.getService(RenderingEngineManager.class).getDefaultVisualLexicon();
		VisualProperty customGraphics1 = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_1");
		VisualProperty customGraphics2 = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_2");
		VisualProperty customGraphics3 = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_3");

		CyCustomGraphics cg = new EmptyCustomGraphics();

		// Override our current style through overrides
		for (View<CyNode> nv: view.getNodeViews()) {
			if (nodeList.contains(nv.getModel()) || nodes.contains(nv.getModel())) {
				nv.setLockedValue(BasicVisualLexicon.NODE_TRANSPARENCY, 255);
			} else {
				nv.setLockedValue(customGraphics1, cg);
				nv.setLockedValue(customGraphics2, cg);
				nv.setLockedValue(customGraphics3, cg);
				nv.setLockedValue(BasicVisualLexicon.NODE_TRANSPARENCY, 20);
			}
		}
		for (View<CyEdge> ev: view.getEdgeViews()) {
			if (edgeList.contains(ev.getModel())) {
				ev.setLockedValue(BasicVisualLexicon.EDGE_TRANSPARENCY, 255);
			} else {
				ev.setLockedValue(BasicVisualLexicon.EDGE_TRANSPARENCY, 20);
			}
		}
	}

	public static void clearHighlight(StringManager manager, CyNetworkView view) {
		if (view == null) return;

		VisualLexicon lex = manager.getService(RenderingEngineManager.class).getDefaultVisualLexicon();
		VisualProperty customGraphics1 = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_1");
		VisualProperty customGraphics2 = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_2");
		VisualProperty customGraphics3 = lex.lookup(CyNode.class, "NODE_CUSTOMGRAPHICS_3");

		for (View<CyNode> nv: view.getNodeViews()) {
			nv.clearValueLock(customGraphics1);
			nv.clearValueLock(customGraphics2);
			nv.clearValueLock(customGraphics3);
			nv.clearValueLock(BasicVisualLexicon.NODE_TRANSPARENCY);
		}

		for (View<CyEdge> ev: view.getEdgeViews()) {
			ev.clearValueLock(BasicVisualLexicon.EDGE_TRANSPARENCY);
		}
	}

	public static void hideStringColors(StringManager manager, CyNetworkView view, boolean show) {
		VisualStyle style = getStyle(manager, view);
		if (style == null || !style.getTitle().contains(STYLE_NAME_SIMPLE)) return;
		
		// Don't overwrite a mapping the user added
		VisualMappingFunction<?,Paint> function = style.getVisualMappingFunction(BasicVisualLexicon.NODE_FILL_COLOR);

		if (function != null && function.getMappingColumnName() != CyNetwork.NAME)
			return;

		if (show) {
			updateColorMap(manager, style, view.getModel());
		} else {
			style.removeVisualMappingFunction(BasicVisualLexicon.NODE_FILL_COLOR);
		}

		// alternative fix by Marc ... to check 
	}

	public static void hideSingletons(CyNetworkView view, boolean show) {
		CyNetwork net = view.getModel();
		for (View<CyNode> nv: view.getNodeViews()) {
			CyNode node = nv.getModel();
			List<CyEdge> edges = net.getAdjacentEdgeList(node, CyEdge.Type.ANY);
			if (edges != null && edges.size() > 0) continue;
			if (!show)
				nv.setLockedValue(BasicVisualLexicon.NODE_VISIBLE, false);
			else
				nv.clearValueLock(BasicVisualLexicon.NODE_VISIBLE);
		}
	}

	private static List<String> getColorList(Map<EnrichmentTerm, String> selectedTerms) {
		List<String> colorList = new ArrayList<String>();
		for (EnrichmentTerm term : selectedTerms.keySet()) {
			String color = selectedTerms.get(term);
			if (color != null) {
				colorList.add(color);
			} else {
				colorList.add("");
			}
		}
		return colorList;
	}
	
	private static List<String> getTermNames(CyNetwork network, CyTable nodeTable,
	                                         Map<EnrichmentTerm, String> selectedTerms) { 
		List<String> shownTermNames = new ArrayList<>();
		boolean firstTerm = true;
		for (EnrichmentTerm term : selectedTerms.keySet()) {
			String selTerm = term.getName();
			shownTermNames.add(selTerm);
			List<Long> enrichedNodeSUIDs = term.getNodesSUID();
			for (CyNode node : network.getNodeList()) {
				List<Integer> nodeTermsIntegers = nodeTable.getRow(node.getSUID())
						.getList(EnrichmentTerm.colEnrichmentTermsIntegers, Integer.class);
				List<String> nodeTermsNames = nodeTable.getRow(node.getSUID())
						.getList(EnrichmentTerm.colEnrichmentTermsNames, String.class);
				if (firstTerm || nodeTermsIntegers == null)
					nodeTermsIntegers = new ArrayList<Integer>();
				if (firstTerm || nodeTermsNames == null) {
					nodeTermsNames = new ArrayList<String>();
				}
				if (enrichedNodeSUIDs.contains(node.getSUID())) {
					nodeTermsNames.add(selTerm);
					nodeTermsIntegers.add(new Integer(1));
				} else {
					nodeTermsNames.add("");
					nodeTermsIntegers.add(new Integer(0));
				}
				nodeTable.getRow(node.getSUID()).set(EnrichmentTerm.colEnrichmentTermsIntegers, nodeTermsIntegers);
				nodeTable.getRow(node.getSUID()).set(EnrichmentTerm.colEnrichmentTermsNames, nodeTermsNames);
			}
			if (firstTerm) firstTerm = false;
		}
		return shownTermNames;
	}

	private static String nodeColors(List<String> colors, List<Integer> nodeTermFlags, ChartType type) {
		boolean foundTerm = false;
		for (Integer term: nodeTermFlags) {
			if (term > 0) {
				foundTerm = true;
				break;
			}
		}
		if (!foundTerm) return null;

		String colorString = "";
		if (type.equals(ChartType.FULL)|| type.equals(ChartType.PIE)) {
			for (String color: colors) {
				colorString += color+",";
			}
		} else {
			for (int i = 0; i < colors.size(); i++) {
				if (nodeTermFlags.get(i) > 0) {
					if (type.equals(ChartType.TEETH))
						colorString += colors.get(i)+"ff,";
					else
						colorString += colors.get(i)+",";
				} else {
					if (type.equals(ChartType.TEETH))
						colorString += "#ffffff00,";
					else
						colorString += "#ffffff,";
					nodeTermFlags.set(i, new Integer(1));
				}
			}
			if (!foundTerm) return null;
		}
		if (type.equals(ChartType.PIE) || type.equals(ChartType.SPLIT_PIE))
			return PIE_CHART+colorString.substring(0, colorString.length()-1)+"\"";
		if (type.equals(ChartType.TEETH))
			return CIRCOS_CHART2+colorString.substring(0, colorString.length()-1)+"\"";
		return CIRCOS_CHART+colorString.substring(0, colorString.length()-1)+"\"";
	}

	public static VisualStyle getStyle(StringManager manager, CyNetworkView view) {
		VisualMappingManager vmm = manager.getService(VisualMappingManager.class);
		VisualStyle style = null;
	 	if (view != null)
			style	= vmm.getVisualStyle(view);
		else {
			String styleName = getStyleName(manager, view.getModel());
			for (VisualStyle s: vmm.getAllVisualStyles()) {
				if (s.getTitle().equals(styleName)) {
					style = s;
					break;
				}
			}
		}

		return style;
	}

	private static String getStyleName(StringManager manager, CyNetwork network) {
		String networkName = manager.getNetworkName(network);
		String styleName = STYLE_NAME_SIMPLE;
		if (networkName.startsWith("String Network")
				|| networkName.startsWith(ModelUtils.DEFAULT_NAME_STRING)
				|| networkName.startsWith(ModelUtils.DEFAULT_NAME_STITCH)) {
			String[] parts = networkName.split("_");
			if (parts.length == 1) {
				String[] parts2 = networkName.split(" - ");
				if (parts2.length == 2)
					styleName = styleName +" - "+parts2[1];
			} else if (parts.length == 2)
				styleName = styleName + "_"+parts[1];
		}
		return styleName;
	}
}

