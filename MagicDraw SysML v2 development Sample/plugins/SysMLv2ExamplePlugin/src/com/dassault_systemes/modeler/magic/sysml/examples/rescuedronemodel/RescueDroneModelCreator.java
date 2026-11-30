package com.dassault_systemes.modeler.magic.sysml.examples.rescuedronemodel;

import com.dassault_systemes.modeler.foundation.model.ModelElement;
import com.dassault_systemes.modeler.kerml.diagram.ConnectorPath;
import com.dassault_systemes.modeler.kerml.diagram.FeatureOnBorderShape;
import com.dassault_systemes.modeler.kerml.diagram.FeatureShape;
import com.dassault_systemes.modeler.kerml.diagram.TextBoxShape;
import com.dassault_systemes.modeler.kerml.find.Finder;
import com.dassault_systemes.modeler.kerml.libraries.AbstractLibrary;
import com.dassault_systemes.modeler.kerml.libraries.standard.ScalarValuesLibrary;
import com.dassault_systemes.modeler.kerml.model.*;
import com.dassault_systemes.modeler.kerml.model.Flows;
import com.dassault_systemes.modeler.kerml.model.kerml.*;
import com.dassault_systemes.modeler.kerml.model.kerml.Package;
import com.dassault_systemes.modeler.kerml.view.style.kermlstyles.*;
import com.dassault_systemes.modeler.sysml.diagram.*;
import com.dassault_systemes.modeler.sysml.diagram.compartments.CompartmentManager;
import com.dassault_systemes.modeler.sysml.diagram.compartments.descriptors.CompartmentDescriptorID;
import com.dassault_systemes.modeler.sysml.dsl.ViewTypes;
import com.dassault_systemes.modeler.sysml.libraries.standard.*;
import com.dassault_systemes.modeler.sysml.model.*;
import com.dassault_systemes.modeler.sysml.model.ElementsFactory;
import com.dassault_systemes.modeler.sysml.model.sysml.*;
import com.dassault_systemes.modeler.sysml.view.style.sysmlstyles.*;
import com.nomagic.magicdraw.uml.symbols.PresentationElement;
import com.nomagic.magicdraw.uml.symbols.paths.PathElement;
import com.nomagic.magicdraw.uml.symbols.shapes.ShapeElement;
import org.eclipse.emf.ecore.EClass;

import javax.annotation.CheckForNull;
import java.awt.*;
import java.lang.Class;
import java.util.*;
import java.util.List;

/**
 * Creates the RescueDrone sample model structure.
 *
 * @author Mindaugas Genutis
 * @author Muhammad Zeshan
 * @author Smithin Venugopal
 */
public class RescueDroneModelCreator
{
	private static final String EMPTY_NAME = "";
	private static final Point DEFAULT_SYMBOL_LOCATION = new Point(100, 100);

	private final Namespace namespace;

	private final ElementsFactory elementsFactory;

	private final ActionsLibrary actionsLibrary;
	private final StatesLibrary statesLibrary;
	private final ScalarValuesLibrary scalarValuesLibrary;
	private final ISQBaseLibrary isqBaseLibrary;
	private final USCustomaryUnitsLibrary customaryUnitsLibrary;
	private final VerificationCasesLibrary verificationCasesLibrary;
	private final ISQElectromagnetismLibrary isqElectromagnetismLibrary;
	private final ISQMechanicsLibrary isqMechanicsLibrary;
	private final SILibrary siLibrary;

	private ActionUsage locatePersonAction;
	private ActionUsage viewLocationAction;
	private ActionUsage requestSearchAction;
	private ActionUsage executeSearchMissionAction;
	private ActionUsage degradeLinkAction;
	private ActionUsage executeSearchMission;
	private ActionUsage provideDCPwrAction;
	private ActionUsage connectDCPwr;
	private ActionUsage detectTarget;
	private ActionUsage transmitLocation;

	private ItemDefinition searchCmd;
	private ItemDefinition targetLocation;
	private AttributeDefinition dcPwr;

	private RequirementUsage rescueDroneSpecification;
	private RequirementUsage mission;
	private RequirementUsage searchAccuracy;
	private RequirementUsage responseTime;
	private RequirementUsage physicalRequirement;
	private RequirementUsage weightRequirement;

	private PartUsage rescueDrone;
	private PerformActionUsage locatePersonPerformAction;
	private AttributeUsage mass;
	private AttributeUsage locationAccuracy;
	private AttributeUsage time;

	private Package rescueDroneSpecificationAndDesignRequirements;
	private Package rescueDroneSpecificationAndDesignParts;
	private Package actionsPackage;
	private PortUsage cmdPort;
	private PortUsage locationOutPort;
	private Package partsPackage;
	private PartUsage context;
	private PartUsage operator;
	private PartUsage rescueDronePart;
	private PartUsage environment;
	private PortUsage operatorP1Port;
	private PortUsage rescueDroneSearchCmdPort;
	private ConnectionUsage operatorToRescueDrone;
	private ConnectionUsage rescueDroneToEnvironment;
	private ConnectionUsage environmentToOperator;
	private PresentationElement rescueDroneShape;
	private PresentationElement executeSearchShape;
	ShapeElement environmentShape;

	@CheckForNull
	private Diagram contextDiagram;
	private PerformActionUsage locatePersondegradeLinkPerformActionUsage;

	private final PresentationElementsManager manager = PresentationElementsManager.getInstance();
	private PartUsage switchPart;

	public RescueDroneModelCreator(Namespace namespace)
	{
		this.namespace = namespace;

		elementsFactory = ElementsFactory.get(namespace);

		actionsLibrary = Libraries.getInstance(namespace).Actions();
		statesLibrary = Libraries.getInstance(namespace).States();
		scalarValuesLibrary = Libraries.getInstance(namespace).ScalarValues();
		isqBaseLibrary = Libraries.getInstance(namespace).IsqBase();
		customaryUnitsLibrary = Libraries.getInstance(namespace).UsCustomaryUnits();
		verificationCasesLibrary = Libraries.getInstance(namespace).VerificationCases();
		isqElectromagnetismLibrary = Libraries.getInstance(namespace).IsqElectromagnetism();
		isqMechanicsLibrary = Libraries.getInstance(namespace).IsqMechanics();
		siLibrary = Libraries.getInstance(namespace).Si();
	}

	public void createRescueDroneModel()
	{
		Package rescueDronePackage = createPackage(namespace, "RescueDrone");
		importStandardLibraries(rescueDronePackage);

		Package definitions = createDefinitions(rescueDronePackage);
		createNamespaceImport(rescueDronePackage, definitions, VisibilityKind.PRIVATE);

		Package contextPackage = createContextPackage(rescueDronePackage);
		createSpecificationAndDesignPackage(rescueDronePackage);
		createAnalysisPackage(rescueDronePackage);
		createVerificationPackage(rescueDronePackage);

		createPartsForContextPackage(contextPackage);
		createDiagrams();
	}

	public void findAndChangeStyle()
	{
		if (contextDiagram != null)
		{
			//find element on the diagram
			PresentationElement contextShape = contextDiagram.findPresentationElement(context, FeatureShape.class);
			//find element inside the element 2nd level
			PresentationElement environmentShape = contextDiagram.findPresentationElement(environment, FeatureShape.class);
			//find element inside the element 3rd level
			PresentationElement locatePersonPerformActionShape = contextDiagram.findPresentationElement(locatePersondegradeLinkPerformActionUsage, FeatureShape.class);

			PresentationElement rescueDronePartShape = contextDiagram.findPresentationElement(rescueDronePart, FeatureShape.class);

			//find port on the shape
			PresentationElement incidentLocationPortShape = contextDiagram.findPresentationElement(operatorP1Port, FeatureOnBorderShape.class);
			//finding the connector
			PresentationElement environmentToOperatorPath = contextDiagram.findPresentationElement(environmentToOperator, ConnectorPath.class);

			PresentationElement operatorToRescueDronePath = contextDiagram.findPresentationElement(operatorToRescueDrone, ConnectorPath.class);

			if (contextShape != null && environmentShape != null && locatePersonPerformActionShape != null && incidentLocationPortShape != null &&
				environmentToOperatorPath != null && rescueDronePartShape != null && operatorToRescueDronePath != null)
			{
				setShapeStyle(contextShape, Color.RED);
				setShapeStyle(environmentShape, Color.BLUE);
				setShapeStyle(locatePersonPerformActionShape, Color.GRAY);
				setShapeStyle(incidentLocationPortShape, Color.GRAY);
				manager.changeStyle(environmentToOperatorPath, SymbolStyle.class, style -> style.setPenColor(Color.PINK));

				CompartmentManager.showCompartmentElements(contextShape, CompartmentDescriptorID.PARTS_COMPARTMENT_ID, List.of(operator, environment));

				displayCompartment(environmentShape, ActionsCompartmentStyle.class);
				displayCompartment(rescueDronePartShape, PortsCompartmentStyle.class);

				CompartmentManager.hideCompartmentElement(rescueDronePartShape, CompartmentDescriptorID.PORTS_COMPARTMENT_ID, rescueDroneSearchCmdPort);

				hidePayloadCompartment(operatorToRescueDronePath);
			}
		}
	}

	private void hidePayloadCompartment(PresentationElement operatorToRescueDronePath)
	{
		List<Feature> payloadFeatures = findPayloadsForType(operatorToRescueDronePath, searchCmd);
		if (!payloadFeatures.isEmpty())
		{
			CompartmentManager.hideCompartmentElement(operatorToRescueDronePath, CompartmentDescriptorID.PAYLOAD_SOURCE_TO_TARGET_COMPARTMENT_ID,
													  payloadFeatures.getFirst());
		}
	}

	private static List<Feature> findPayloadsForType(PresentationElement presentationElement, ItemDefinition payloadItem)
	{
		ModelElement modelElement = presentationElement.getModelElement();
		if (modelElement instanceof Type type)
		{
			return Payloads.getPayloadFeaturesOfTypes(type, List.of(payloadItem));
		}
		return List.of();
	}

	public void enableCompartmentOnActionsForExecuteSearchShape()
	{
		displayCompartment(executeSearchShape, ItemsCompartmentStyle.class);
		displayCompartment(executeSearchShape, ParametersCompartmentStyle.class);
	}

	private void displayCompartment(PresentationElement contextShape, Class<? extends CompartmentStyle> compartmentStyleClass)
	{
		manager.changeStyle(contextShape, compartmentStyleClass, style -> style.setShowCompartment(true));
	}

	private void setShapeStyle(PresentationElement contextShape, Color red)
	{
		manager.changeStyle(contextShape, SymbolStyle.class, style -> style.setFillColor(red));
	}

	private void importStandardLibraries(Package rescueDronePackage)
	{
		createNamespaceImports(rescueDronePackage, scalarValuesLibrary.getLibraryPackages(), VisibilityKind.PRIVATE);
		createNamespaceImports(rescueDronePackage, siLibrary.getLibraryPackages(), VisibilityKind.PRIVATE);
		createNamespaceImports(rescueDronePackage, customaryUnitsLibrary.getLibraryPackages(), VisibilityKind.PRIVATE);
	}

	private void createDiagrams()
	{
		createContextDiagram();
		createDiagramAndShapeForRescueDrone();
		createDiagramAndShapeForExecuteSearchMission();
	}

	private void createDiagramAndShapeForExecuteSearchMission()
	{
		executeSearchShape = Objects.requireNonNull(createDiagramAndShapeElementFor(actionsPackage, executeSearchMission));
	}

	private void createDiagramAndShapeForRescueDrone()
	{
		rescueDroneShape = Objects.requireNonNull(createDiagramAndShapeElementFor(rescueDroneSpecificationAndDesignRequirements, rescueDroneSpecification));
	}

	public void displayTreeStyleFeaturesForRescueDrone()
	{
		Displaying.displayFeaturesTreeViewRecursively(rescueDroneShape);
	}

	public void displayNestedActionsForExecuteSearchShape()
	{
		Displaying.displayActionsNestedView(executeSearchShape);
	}

	public void displayNestedFeaturesForEnvironmentShape()
	{
		Displaying.displayFeaturesNestedView(environmentShape);
	}

	public void displaySwimlanesCreateNewPerformerAndInsertMissingPerformer()
	{
		PresentationElement performAction = createDiagramAndShapeElementFor(partsPackage, locatePersonPerformAction);

		if (performAction != null)
		{
			Collection<PresentationElement> presentationElements = Displaying.displaySwimlanesAndPerformedActions(performAction);
			PerformerHeaderShape switchPartHeaderShape = findHeaderShapeForPerformer(presentationElements, switchPart);
			if (switchPartHeaderShape != null)
			{
				PartUsage flightController = createPartUsage(rescueDrone, "flightController");
				Displaying.displayMissingPerformersOnLeft(switchPartHeaderShape, List.of(flightController));
			}
			findPerformerHeaderShapeAndDisplayMissingPerformer(performAction);
		}
	}

	@CheckForNull
	private static PerformerHeaderShape findHeaderShapeForPerformer(Collection<? extends PresentationElement> presentationElements, PartUsage performer)
	{
		return presentationElements.stream()
				.filter(PerformerHeaderShape.class::isInstance)
				.map(PerformerHeaderShape.class::cast)
				.filter(header -> header.getModelElement() == performer)
				.findFirst()
				.orElse(null);
	}

	private void findPerformerHeaderShapeAndDisplayMissingPerformer(PresentationElement performAction)
	{
		PerformersShape shape = performAction.getPresentationElements()
				.stream()
				.filter(PerformersShape.class::isInstance)
				.map(PerformersShape.class::cast)
				.findFirst()
				.orElse(null);

		if (shape != null)
		{
			PerformerHeaderShape performer = findHeaderShapeForPerformer(shape.getAllHeaders(), switchPart);
			if (performer != null)
			{
				PartUsage propulsionSystem = createPartUsage(rescueDrone, "propulsionSystem");
				Displaying.displayMissingPerformersOnRight(performer, List.of(propulsionSystem));
			}
		}

	}

	@CheckForNull
	private static PresentationElement createDiagramAndShapeElementFor(Element owner, Element element)
	{
		Diagram diagram = Diagrams.createDiagram(owner, ViewTypes.GENERAL_VIEW_TYPE, true);
		if (diagram != null)
		{
			PresentationElementsManager manager = PresentationElementsManager.getInstance();
			return manager.createShapeElement(element, diagram, DEFAULT_SYMBOL_LOCATION);
		}
		return null;
	}

	private void createContextDiagram()
	{
		contextDiagram = Diagrams.createDiagram(partsPackage, ViewTypes.INTERCONNECTION_VIEW_TYPE, true);
		if (contextDiagram != null)
		{
			PresentationElementsManager manager = PresentationElementsManager.getInstance();

			createRescueDroneTextBox(contextDiagram);

			PresentationElement contextShape = manager.createShapeElement(context, contextDiagram, new Point(120, 135));

			environmentShape = manager.createShapeElement(environment, contextShape, new Point(140, 180));

			ShapeElement operatorShape = initializeOperatorShape(contextShape);

			ShapeElement operatorPort = manager.createShapeElement(operatorP1Port, operatorShape, new Point(190, 290), true);

			ShapeElement rescuedDroneShape = manager.createShapeElement(rescueDronePart, contextShape, new Point(460, 180));
			ShapeElement searchDronePort = manager.createShapeElement(rescueDroneSearchCmdPort, rescuedDroneShape, new Point(370, 190), true);

			PathElement operatorToRescueDronePath = manager.createPathElement(operatorToRescueDrone, contextDiagram, operatorPort, searchDronePort);
			manager.createPathElement(rescueDroneToEnvironment, contextDiagram, rescuedDroneShape, environmentShape);
			manager.createPathElement(environmentToOperator, contextDiagram, environmentShape, operatorShape);

			List<Point> breakPoints = Arrays.asList(new Point(458, 197), new Point(300, 240), new Point(453, 240), new Point(300, 290));
			manager.changePathPoints(operatorToRescueDronePath, new Point(300, 290), new Point(458, 197), breakPoints);
		}
	}

	private ShapeElement initializeOperatorShape(PresentationElement contextShape)
	{
		ShapeElement operatorShape = manager.createShapeElement(operator, contextShape, new Point(300, 280));

		manager.changeStyle(operatorShape, FeatureStyle.class, style -> {
			style.setShowFullText(true);
			style.setShowInheritedSign(true);
		});
		setShapeStyle(operatorShape, Color.WHITE);

		manager.changeStyle(operatorShape, AttributesCompartmentStyle.class, style -> {
			style.setShowFullText(true);
			style.setShowInheritedSign(true);
		});

		return operatorShape;
	}

	private void createRescueDroneTextBox(Diagram contextDiagram)
	{
		TextBoxShape textBoxShape = manager.createTextBoxShape(contextDiagram, new Point(290, 100));
		textBoxShape.getTextObject().setText("RescueDrone");

		manager.changeStyle(textBoxShape, SymbolStyle.class, style -> {
			style.setTextColor(Color.RED);
			style.setLineWidth(5);
		});
	}

	private Package createDefinitions(Package owner)
	{
		Package definitionsPackage = createPackage(owner, "Definitions");
		searchCmd = createItemDefinition(definitionsPackage, "SearchCmd");
		targetLocation = createItemDefinition(definitionsPackage, "TargetLocation");
		dcPwr = createAttributeDefinition(definitionsPackage, "DCPwr");
		return definitionsPackage;
	}

	private Package createContextPackage(Package rescueDronePackage)
	{
		Package contextPackage = createPackage(rescueDronePackage, "ContextPkg");
		createRequirements(contextPackage);
		createContextActions(contextPackage);
		return contextPackage;
	}

	private void createSpecificationAndDesignPackage(Package rescueDronePackage)
	{
		Package specificationAndDesignPackage = createPackage(rescueDronePackage, "RescueDroneSpecificationAndDesign");

		rescueDroneSpecificationAndDesignRequirements = createRescueDroneSpecificationAndDesignRequirements(specificationAndDesignPackage);
		actionsPackage = createRescueDroneSpecificationAndDesignActions(specificationAndDesignPackage);
		rescueDroneSpecificationAndDesignParts = createRescueDroneSpecificationAndDesignParts(specificationAndDesignPackage);

		createRescueDroneSpecificationAndDesignRequirementsAllocation(
				specificationAndDesignPackage,
				rescueDroneSpecificationAndDesignRequirements,
				rescueDroneSpecificationAndDesignParts
		);
	}

	private void createAnalysisPackage(Package rescueDronePackage)
	{
		Package analysisPackage = createPackage(rescueDronePackage, "Analysis");
		CalculationDefinition calculationDefinition = createBatteryPowerCalculationDefinition(analysisPackage);
		createBatteryPowerAttribute(analysisPackage, calculationDefinition);
		createAnalysisComment(analysisPackage);
	}

	private void createVerificationPackage(Package rescueDronePackage)
	{
		Package verificationPackage = createPackage(rescueDronePackage, "Verification");
		importVerificationDependencies(verificationPackage);
		VerificationCaseUsage massTest = createVerificationCaseUsage(verificationPackage, "massTest");
		createSubject(massTest, rescueDrone, "systemUnderTest");

		createVerificationUsageObjective(
				massTest,
				"Verify system under test satisfies its weight requirement",
				List.of(rescueDroneSpecification, physicalRequirement, weightRequirement)
		);

		createMetaData(massTest);
		createVerificationActions(massTest);
	}

	private void createVerificationActions(VerificationCaseUsage massTest)
	{
		createAction(massTest, "placeSystemOnScale");
		createAction(massTest, "weighSystem");
		createAction(massTest, "evaluateResult");
		createAction(massTest, "removeSystemFromScale");
	}

	private void importVerificationDependencies(Package verificationPackage)
	{
		createNamespaceImport(verificationPackage, rescueDroneSpecificationAndDesignRequirements);
		createNamespaceImport(verificationPackage, rescueDroneSpecificationAndDesignParts);
		createNamespaceImports(verificationPackage, verificationCasesLibrary.getLibraryPackages(), VisibilityKind.PUBLIC);
	}

	private void createPartsForContextPackage(Package contextPackage)
	{
		partsPackage = createPackage(contextPackage, "Parts");
		context = createPartUsage(partsPackage, "context");

		createAttributeUsage(context, "searchArea");
		PerformActionUsage locatePersonPerformActionUsage = createPerformActionUsage(context, locatePersonAction);
		createSuccessionAsUsage(locatePersonPerformActionUsage, viewLocationAction, actionsLibrary.Action().done().getElement());

		OperatorSubsystem operatorSubsystem = createOperatorSubsystem(context, locatePersonPerformActionUsage);
		RescueDroneSubsystem rescueDroneSubsystem = createRescueDroneSubsystem(context, locatePersonPerformActionUsage);
		EnvironmentSubsystem environmentSubsystem = createEnvironmentSubsystem(context, locatePersonPerformActionUsage);

		createConnectionUsages(context, operatorSubsystem, rescueDroneSubsystem, environmentSubsystem);
	}

	private OperatorSubsystem createOperatorSubsystem(PartUsage context, PerformActionUsage locatePersonPerformActionUsage)
	{
		operator = createPartUsage(context, "operator");
		operatorP1Port = createPortUsage(operator, "p1");
		ItemUsage searchCmdOut = createItemUsage(operatorP1Port, "searchCmd", FeatureDirectionKind.OUT);

		PortUsage operatorP2Port = createPortUsage(operator, "p2");
		ItemUsage locationIn = createItemUsage(operatorP2Port, "location", FeatureDirectionKind.IN);

		createPerformActionUsage(operator, List.of(locatePersonPerformActionUsage, requestSearchAction));
		createPerformActionUsage(operator, List.of(locatePersonPerformActionUsage, viewLocationAction));

		return new OperatorSubsystem(operator, operatorP1Port, searchCmdOut, operatorP2Port, locationIn);
	}

	private RescueDroneSubsystem createRescueDroneSubsystem(PartUsage context, PerformActionUsage locatePersonPerformActionUsage)
	{
		rescueDronePart = createPartUsage(context, "rescueDrone");
		Subsettings.addSubsetted(rescueDronePart, rescueDrone);

		rescueDroneSearchCmdPort = createPortUsage(rescueDronePart, EMPTY_NAME);
		Redefinitions.addRedefined(rescueDroneSearchCmdPort, cmdPort);
		ItemUsage rescueDroneSearchCmdIn = createItemUsage(rescueDroneSearchCmdPort, "searchCmd", FeatureDirectionKind.IN);

		PortUsage rescueDroneLocationPort = createPortUsage(rescueDronePart, EMPTY_NAME);
		Redefinitions.addRedefined(rescueDroneLocationPort, locationOutPort);
		ReferenceUsage rescueDroneLocationOut = createReferenceUsage(rescueDroneLocationPort, "location", FeatureDirectionKind.OUT);

		PerformActionUsage performActionUsage = createPerformActionUsage(rescueDronePart, List.of(locatePersonPerformActionUsage, executeSearchMissionAction));
		Redefinitions.addRedefined(performActionUsage, locatePersonPerformAction);

		return new RescueDroneSubsystem(rescueDronePart, rescueDroneSearchCmdPort, rescueDroneSearchCmdIn, rescueDroneLocationPort, rescueDroneLocationOut);
	}

	private EnvironmentSubsystem createEnvironmentSubsystem(PartUsage context, PerformActionUsage locatePersonPerformActionUsage)
	{
		environment = createPartUsage(context, "environment");
		PartUsage interferenceSource = createPartUsage(environment, "interferenceSource");
		createAttributeUsage(interferenceSource, "interferenceLevel");

		PortUsage incidentLocationPort = createPortUsage(interferenceSource, "p1");
		ItemUsage incidentLocationIn = createItemUsage(incidentLocationPort, "incidentLocation", FeatureDirectionKind.IN);

		PortUsage degradedLocationPort = createPortUsage(interferenceSource, "p2");
		ItemUsage degradedLocationOut = createItemUsage(degradedLocationPort, "degradedLocation", FeatureDirectionKind.OUT);

		locatePersondegradeLinkPerformActionUsage = createPerformActionUsage(environment, List.of(locatePersonPerformActionUsage, degradeLinkAction));

		return new EnvironmentSubsystem(environment, interferenceSource, incidentLocationPort, incidentLocationIn, degradedLocationPort, degradedLocationOut);
	}

	private void createConnectionUsages(PartUsage context, OperatorSubsystem operatorSubsystem, RescueDroneSubsystem rescueDroneSubsystem,
										EnvironmentSubsystem environmentSubsystem)
	{
		operatorToRescueDrone = createConnectionUsageWithFlowUsage(context, List.of(operatorSubsystem.operator, operatorSubsystem.searchCmdPort),
																   List.of(rescueDroneSubsystem.rescueDronePart, rescueDroneSubsystem.searchCmdPort),
																   operatorSubsystem.searchCmdOut, rescueDroneSubsystem.searchCmdIn, searchCmd);

		rescueDroneToEnvironment = createConnectionUsageWithFlowUsage(context, List.of(rescueDroneSubsystem.rescueDronePart, rescueDroneSubsystem.locationPort),
																	  List.of(environmentSubsystem.environment, environmentSubsystem.interferenceSource,
																			  environmentSubsystem.incidentLocationPort),
																	  rescueDroneSubsystem.locationOut, environmentSubsystem.incidentLocationIn, targetLocation);

		environmentToOperator = createConnectionUsageWithFlowUsage(context,
																   List.of(environmentSubsystem.environment, environmentSubsystem.interferenceSource,
																		   environmentSubsystem.degradedLocationPort),
																   List.of(operatorSubsystem.operator, operatorSubsystem.locationPort),
																   environmentSubsystem.degradedLocationOut, operatorSubsystem.locationIn, targetLocation);
	}

	private Package createRescueDroneSpecificationAndDesignParts(Package specificationAndDesignPackage)
	{
		Package partsPackage = createPackage(specificationAndDesignPackage, "Parts");

		rescueDrone = createPartUsage(partsPackage, "rescueDrone");
		mass = createAttributeUsage(rescueDrone, "mass");
		Subsettings.addSubsetted(mass, findUnit("mass", isqBaseLibrary));
		locationAccuracy = createAttributeUsage(rescueDrone, "locationAccuracy", scalarValuesLibrary.Real().getElement());
		time = createAttributeUsage(rescueDrone, "responseTime", scalarValuesLibrary.Real().getElement());
		cmdPort = createPortUsage(rescueDrone, "cmdPort");
		locationOutPort = createPortUsage(rescueDrone, "locationOutPort");
		createPortUsage(rescueDrone, "operatorLinkPort");
		locatePersonPerformAction = createPerformActionUsage(rescueDrone, executeSearchMission);

		buildRescueDroneStates();
		buildBatteryPart();
		buildSwitchPart();
		buildSensorsPart();
		buildRadioLinkPart();
		buildStructurePart();

		return partsPackage;
	}

	private void buildRescueDroneStates()
	{
		ExhibitStateUsage rescueDroneStates = createExhibitStateUsage(rescueDrone, "rescueDroneStates");
		StateUsage idle = createStateUsage(rescueDroneStates, "idle");
		StateUsage searching = createStateUsage(rescueDroneStates, "searching");

		PerformActionUsage doExecuteSearchMission = createPerformActionUsage(List.of(locatePersonPerformAction));
		Elements.setOwningMembership(doExecuteSearchMission, searching, SysMLPackage.eINSTANCE.getStateSubactionMembership());
		((StateSubactionMembership) doExecuteSearchMission.getOwningMembership()).setKind(StateSubactionKind.DO);

		createTransitionUsageWithSuccession(rescueDroneStates, statesLibrary.StateAction().start().getElement(), idle);
		createTransitionUsageWithAcceptActionUsage(rescueDroneStates, idle, searching, "idle_to_searching", cmdPort, "searchCmd");
		createTransitionUsageWithAcceptActionUsage(rescueDroneStates, searching, idle, "searching_to_idle", cmdPort, "searchCmd");
	}

	private void buildBatteryPart()
	{
		PartUsage batteryPart = createPartUsage(rescueDrone, "battery");
		batteryPart.setIsReference(true);
		Multiplicities.setMultiplicity(batteryPart, "2");

		PortUsage dcPwrOutPort = createPortUsage(batteryPart, "dcPwrOutPort");
		createPerformActionUsage(batteryPart, List.of(executeSearchMission, provideDCPwrAction));

		configureDCPowerPortAttributes(dcPwrOutPort);
	}

	private void configureDCPowerPortAttributes(PortUsage dcPwrOutPort)
	{
		configureVoltageAttribute(dcPwrOutPort);
		configureCurrentAttribute(dcPwrOutPort);
		configurePowerItem(dcPwrOutPort);
	}

	private void configureVoltageAttribute(PortUsage dcPwrOutPort)
	{
		AttributeUsage voltageAttribute = createAttributeUsage(dcPwrOutPort, "v");
		Subsettings.addSubsetted(voltageAttribute, findUnit("voltage", isqElectromagnetismLibrary));

		FeatureReferenceExpression voltageUnitReference = createFeatureReferenceExpression(voltageAttribute, findUnit("volt", siLibrary));
		OperatorExpression voltageValueExpression = OperatorExpressions.createOperatorExpression(() -> elementsFactory,
																								 OperatorExpressions.L_BRACKET_OPERATOR,
																								 null,
																								 1.5,
																								 voltageUnitReference);
		FeatureValue voltageValue = FeatureValues.setValue(voltageAttribute, voltageValueExpression);
		voltageValue.setIsDefault(true);
	}

	private void configureCurrentAttribute(PortUsage dcPwrOutPort)
	{
		AttributeUsage currentAttribute = createAttributeUsage(dcPwrOutPort, "i", FeatureDirectionKind.OUT);
		Subsettings.addSubsetted(currentAttribute, findUnit("electricCurrent", isqBaseLibrary));
	}

	private void configurePowerItem(PortUsage dcPwrOutPort)
	{
		ItemUsage dcPwrItem = createItemUsage(dcPwrOutPort, "dcPwr", FeatureDirectionKind.OUT);
		Subsettings.addSubsetted(dcPwrItem, findUnit("power", isqMechanicsLibrary));
	}

	private void buildSwitchPart()
	{
		switchPart = createPartUsage(rescueDrone, "switch");
		PortUsage switchCmdPort = createPortUsage(switchPart, "cmdPort");
		createItemUsage(switchCmdPort, "searchCmd", FeatureDirectionKind.IN);

		PortUsage inPort = createPortUsage(switchPart, "inPort");
		AttributeUsage dcPwrIn = createAttributeUsage(inPort, "dcPwrIn", FeatureDirectionKind.IN);
		FeatureTypings.setType(dcPwrIn, dcPwr);

		PortUsage outPort = createPortUsage(switchPart, "outPort");
		AttributeUsage dcPwrOut = createAttributeUsage(outPort, "dcPwrOut", FeatureDirectionKind.OUT);
		FeatureTypings.setType(dcPwrOut, dcPwr);

		createPerformActionUsage(switchPart, List.of(locatePersonPerformAction, connectDCPwr));
	}

	private void buildSensorsPart()
	{
		PartUsage sensorsPart = createPartUsage(rescueDrone, "sensors");
		createAttributeUsage(sensorsPart, "detectionSensitivity", scalarValuesLibrary.Real().getElement());

		PortUsage sensorsDcPwrInPort = createPortUsage(sensorsPart, "dcPwrInPort");
		AttributeUsage sensorsDcPwrIn = createAttributeUsage(sensorsDcPwrInPort, "dcPwrIn", FeatureDirectionKind.IN);
		FeatureTypings.setType(sensorsDcPwrIn, dcPwr);

		PortUsage sensorsLocationOutPort = createPortUsage(sensorsPart, "locationOutPort");
		ItemUsage sensorsLocation = createItemUsage(sensorsLocationOutPort, "location", FeatureDirectionKind.OUT);
		FeatureTypings.setType(sensorsLocation, targetLocation);

		createPerformActionUsage(sensorsPart, List.of(locatePersonPerformAction, detectTarget));
	}

	private void buildRadioLinkPart()
	{
		PartUsage radioLinkPart = createPartUsage(rescueDrone, "radioLink");
		PortUsage radioLocationInPort = createPortUsage(radioLinkPart, "locationInPort");
		ItemUsage radioLocationIn = createItemUsage(radioLocationInPort, "location", FeatureDirectionKind.IN);
		FeatureTypings.setType(radioLocationIn, targetLocation);

		PortUsage radioLocationOutPort = createPortUsage(radioLinkPart, "locationOutPort");
		ItemUsage txLocation = createItemUsage(radioLocationOutPort, "txLocation", FeatureDirectionKind.OUT);
		FeatureTypings.setType(txLocation, targetLocation);

		createPerformActionUsage(radioLinkPart, List.of(locatePersonPerformAction, transmitLocation));
		createPartUsage(radioLinkPart, "antenna");
	}

	private void buildStructurePart()
	{
		PartUsage structurePart = createPartUsage(rescueDrone, "structure");
		createPortUsage(structurePart, "operatorLinkPort");
		createPartUsage(structurePart, "frame");
		createPartUsage(structurePart, "arms");
		createPartUsage(structurePart, "housing");
	}

	private Package createRescueDroneSpecificationAndDesignActions(Package specificationAndDesignPackage)
	{
		Package actionsPackage = createPackage(specificationAndDesignPackage, "Actions");

		// Create main action with its interface usages
		executeSearchMission = createAction(actionsPackage, "executeSearchMission");
		ItemUsage searchCmdIn = createItemUsage(executeSearchMission, "searchCmd", FeatureDirectionKind.IN);
		ItemUsage locationOut = createItemUsage(executeSearchMission, "locationOut", FeatureDirectionKind.OUT);
		Subsettings.addSubsetted(executeSearchMissionAction, executeSearchMission);

		// Create sub-actions
		ProvideDCPwrResult provideDCPwrResult = createProvideDCPwrAction(executeSearchMission);
		ConnectDCPwrResult connectDCPwrResult = createConnectDCPwrAction(executeSearchMission);
		DetectTargetResult detectTargetResult = createDetectTargetAction(executeSearchMission);
		TransmitLocationResult transmitLocationResult = createTransmitLocationAction(executeSearchMission);

		// Wire actions together with bindings and flows
		BindingConnectorAsUsage searchMissionBinding = createBindingConnectorAsUsage(executeSearchMission, List.of(searchCmdIn),
																					 List.of(connectDCPwrResult.action(), connectDCPwrResult.searchCmdIn()));
		createBindingConnectorAsUsage(executeSearchMission, List.of(transmitLocationResult.action(), transmitLocationResult.locationOut()), List.of(locationOut));
		createFlowUsage(executeSearchMission, List.of(provideDCPwrResult.action(), provideDCPwrResult.dcPwrOut()),
						List.of(connectDCPwrResult.action(), connectDCPwrResult.dcPwrIn()));
		createFlowUsage(executeSearchMission, List.of(connectDCPwrResult.action(), connectDCPwrResult.dcPwrOut()),
						List.of(detectTargetResult.action(), detectTargetResult.dcPwrIn()));
		createFlowUsage(executeSearchMission, List.of(detectTargetResult.action(), detectTargetResult.locationOut()),
						List.of(transmitLocationResult.action(), transmitLocationResult.locationIn()));

		createActionFlowDiagram(actionsPackage, searchCmdIn, connectDCPwrResult, searchMissionBinding);
		return actionsPackage;
	}

	private void createActionFlowDiagram(Element actionsPackage, Element searchCmdIn, ConnectDCPwrResult connectDCPwrResult, BindingConnectorAsUsage searchMissionBinding)
	{
		Diagram diagram = Diagrams.createDiagram(actionsPackage, ViewTypes.ACTION_FLOW_VIEW_TYPE, false);
		if (diagram != null)
		{
			ShapeElement contextShape = manager.createShapeElement(executeSearchMission, diagram, new Point(101, 139));
			ShapeElement searchCommandShape = manager.createShapeElement(searchCmdIn, contextShape, new Point(151, 236));
			ShapeElement powerConnectionShape = manager.createShapeElement(connectDCPwrResult.action(), contextShape, new Point(687, 248));
			PathElement pathElement = manager.createPathElement(searchMissionBinding, contextShape, searchCommandShape, powerConnectionShape);

			manager.changeStyle(pathElement, ConnectorStyle.class, style -> style.setShowPayload(false));
			manager.changeStyle(pathElement, PathStyle.class, style -> style.setPathStyle(PathStyleEnum.OBLIQUE));
		}
	}

	private ProvideDCPwrResult createProvideDCPwrAction(ActionUsage parent)
	{
		provideDCPwrAction = createAction(parent, "provideDCPwr");
		AttributeUsage dcPwrOut = createAttributeUsage(provideDCPwrAction, "dcPwr", FeatureDirectionKind.OUT);
		return new ProvideDCPwrResult(provideDCPwrAction, dcPwrOut);
	}

	private ConnectDCPwrResult createConnectDCPwrAction(ActionUsage parent)
	{
		connectDCPwr = createAction(parent, "connectDCPwr");
		ItemUsage searchCmdIn = createItemUsage(connectDCPwr, "searchCmd", FeatureDirectionKind.IN);
		AttributeUsage dcPwrIn = createAttributeUsage(connectDCPwr, "dcPwrIn", FeatureDirectionKind.IN);
		AttributeUsage dcPwrOut = createAttributeUsage(connectDCPwr, "dcPwrOut", FeatureDirectionKind.OUT);
		return new ConnectDCPwrResult(connectDCPwr, searchCmdIn, dcPwrIn, dcPwrOut);
	}

	private DetectTargetResult createDetectTargetAction(ActionUsage parent)
	{
		detectTarget = createAction(parent, "detectTarget");
		AttributeUsage dcPwrIn = createAttributeUsage(detectTarget, "dcPwrIn", FeatureDirectionKind.IN);
		ItemUsage locationOut = createItemUsage(detectTarget, "location", FeatureDirectionKind.OUT);
		return new DetectTargetResult(detectTarget, dcPwrIn, locationOut);
	}

	private TransmitLocationResult createTransmitLocationAction(ActionUsage parent)
	{
		transmitLocation = createAction(parent, "transmitLocation");
		ItemUsage locationIn = createItemUsage(transmitLocation, "locationIn", FeatureDirectionKind.IN);
		ItemUsage locationOut = createItemUsage(transmitLocation, "locationOut", FeatureDirectionKind.OUT);
		return new TransmitLocationResult(transmitLocation, locationIn, locationOut);
	}

	private void createContextActions(Package contextPackage)
	{
		Package actionsPackage = createPackage(contextPackage, "Actions");

		locatePersonAction = createAction(actionsPackage, "locatePerson");
		requestSearchAction = createAction(locatePersonAction, "requestSearch");
		ItemUsage requestSearchCmdOut = createItemUsage(requestSearchAction, "searchCmd", FeatureDirectionKind.OUT);

		executeSearchMissionAction = createAction(locatePersonAction, "executeSearchMission");
		ItemUsage executeSearchMissionIn = createItemUsage(executeSearchMissionAction, EMPTY_NAME, FeatureDirectionKind.IN);
		ItemUsage executeSearchMissionLocationOut = createItemUsage(executeSearchMissionAction, EMPTY_NAME, FeatureDirectionKind.OUT);

		degradeLinkAction = createAction(locatePersonAction, "degradeLink");
		ItemUsage degradeLinkIncidentLocationIn = createItemUsage(degradeLinkAction, "incidentLocation", FeatureDirectionKind.IN);
		ItemUsage degradeLinkIncidentLocationOut = createItemUsage(degradeLinkAction, "degradedLocation", FeatureDirectionKind.OUT);

		viewLocationAction = createAction(locatePersonAction, "viewLocation");
		ItemUsage viewLocationIn = createItemUsage(viewLocationAction, "location", FeatureDirectionKind.IN);

		createSuccessionAsUsage(locatePersonAction, actionsLibrary.Action().start().getElement(), requestSearchAction);
		createFlowUsage(locatePersonAction, List.of(requestSearchAction, requestSearchCmdOut), List.of(executeSearchMissionAction, executeSearchMissionIn));
		createFlowUsage(locatePersonAction, List.of(executeSearchMissionAction, executeSearchMissionLocationOut),
						List.of(degradeLinkAction, degradeLinkIncidentLocationIn));
		createFlowUsage(locatePersonAction, List.of(degradeLinkAction, degradeLinkIncidentLocationOut), List.of(viewLocationAction, viewLocationIn));
	}

	private Package createRescueDroneSpecificationAndDesignRequirements(Package specificationAndDesignPackage)
	{
		Package requirementsPackage = createPackage(specificationAndDesignPackage, "Requirements");

		rescueDroneSpecification = createRequirementUsage(requirementsPackage, "rescueDroneSpecification");

		createUserInterfaceRequirements();
		createMissionRequirements();
		createPhysicalRequirements();
		createAdditionalRequirements();

		return requirementsPackage;
	}

	private void createUserInterfaceRequirements()
	{
		createRequirementUsage(rescueDroneSpecification, "userInterface");
	}

	private void createMissionRequirements()
	{
		mission = createRequirementUsage(rescueDroneSpecification, "mission");
		searchAccuracy = createRequirementUsage(mission, "searchAccuracy",
												"The reported target location error shall be less than TBD meters.");
		responseTime = createRequirementUsage(mission, "responseTime",
											  "The time from search command to first location report shall be less than TBD seconds.");
	}

	private void createPhysicalRequirements()
	{
		physicalRequirement = createRequirementUsage(rescueDroneSpecification, "physical");
		createRequirementUsage(physicalRequirement, "portability");
		createRequirementUsage(physicalRequirement, "size",
							   "The rescue drone shall be less than 18 inches in length.");
		weightRequirement = createWeightRequirement(physicalRequirement);
	}

	private void createAdditionalRequirements()
	{
		createRequirementUsage(rescueDroneSpecification, "reliability");
		createRequirementUsage(rescueDroneSpecification, "cost");
		createRequirementUsage(rescueDroneSpecification, "newRequirement");
	}

	private RequirementUsage createWeightRequirement(RequirementUsage physicalRequirement)
	{
		RequirementUsage weightRequirementUsage = createRequirementUsage(physicalRequirement, "weight", "The weightRequirementUsage shall be less than TBD lbs.");

		AttributeUsage actualWeight = createAttributeUsage(weightRequirementUsage, "actualWeight");
		Subsettings.addSubsetted(actualWeight, isqBaseLibrary.mass().getElement());

		ConstraintUsage constraintUsage = createRequirementConstraintUsage(weightRequirementUsage);

		FeatureReferenceExpression actualWeightReference = createFeatureReferenceExpression(constraintUsage, actualWeight);
		FeatureReferenceExpression poundReference = createFeatureReferenceExpression(constraintUsage, findUnit("'pound (avoirdupois)'", customaryUnitsLibrary));

		OperatorExpression maxWeightExpression = OperatorExpressions.createOperatorExpression(() -> elementsFactory, OperatorExpressions.L_BRACKET_OPERATOR, null, 5,
																							  poundReference);
		OperatorExpression comparisonExpression = OperatorExpressions.createOperatorExpression(() -> elementsFactory, "<=", null, actualWeightReference,
																							   maxWeightExpression);

		Elements.setOwningMembership(comparisonExpression, constraintUsage, KerMLPackage.eINSTANCE.getResultExpressionMembership());

		return weightRequirementUsage;
	}

	private void createRescueDroneSpecificationAndDesignRequirementsAllocation(
			Package specificationAndDesignPackage,
			Package requirementsPackage,
			Package partsPackage)
	{
		Package requirementsAllocationPackage = createPackage(specificationAndDesignPackage, "RequirementsAllocation");
		createNamespaceImport(requirementsAllocationPackage, requirementsPackage);
		createNamespaceImport(requirementsAllocationPackage, partsPackage);

		AllocationUsage systemAllocation = createAllocationUsage(
				requirementsAllocationPackage,
				Collections.singletonList(rescueDroneSpecification),
				Collections.singletonList(rescueDrone)
		);

		Feature sourceEnd = Connectors.getOrCreateEndFeature(systemAllocation, Connectors.SOURCE_INDEX);
		Feature targetEnd = Connectors.getOrCreateEndFeature(systemAllocation, Connectors.TARGET_INDEX);

		createAllocationUsage(systemAllocation, List.of(sourceEnd, physicalRequirement, weightRequirement), List.of(targetEnd, mass));
		createAllocationUsage(systemAllocation, List.of(sourceEnd, mission), List.of(targetEnd, locatePersonPerformAction));
		createAllocationUsage(systemAllocation, List.of(sourceEnd, mission, searchAccuracy), List.of(targetEnd, locationAccuracy));
		createAllocationUsage(systemAllocation, List.of(sourceEnd, mission, responseTime), List.of(targetEnd, time));
	}

	private CalculationDefinition createBatteryPowerCalculationDefinition(Package analysisPackage)
	{
		CalculationDefinition calculationDefinition = elementsFactory.createCalculationDefinition();
		calculationDefinition.setDeclaredName("BatteryPower");
		Elements.setOwningMembership(calculationDefinition, analysisPackage, null);

		AttributeUsage voltage = createAttributeUsage(calculationDefinition, "voltage");
		voltage.setDirection(FeatureDirectionKind.IN);
		Subsettings.addSubsetted(voltage, findUnit("voltage", isqElectromagnetismLibrary));

		AttributeUsage current = createAttributeUsage(calculationDefinition, "current");
		current.setDirection(FeatureDirectionKind.IN);
		Subsettings.addSubsetted(current, findUnit("electricCurrent", isqBaseLibrary));

		AttributeUsage numberBatteriesInSeries = createAttributeUsage(calculationDefinition, "numberBatteriesInSeries", scalarValuesLibrary.Integer().getElement());
		FeatureValue defaultNumberOfBatteries = FeatureValues.setValue(numberBatteriesInSeries, 2);
		defaultNumberOfBatteries.setIsDefault(true);

		Feature returnParameter = Parameters.getOrCreateOwnedReturnParameter(calculationDefinition);
		returnParameter.setDeclaredName("power");
		Subsettings.addSubsetted(returnParameter, returnParameter);

		OperatorExpression seriesVoltageExpression = OperatorExpressions.createOperatorExpression(() -> elementsFactory, "*", null,
																								  createFeatureReferenceExpression(returnParameter,
																																   numberBatteriesInSeries),
																								  createFeatureReferenceExpression(returnParameter, voltage));
		OperatorExpression powerExpression = OperatorExpressions.createOperatorExpression(() -> elementsFactory, "*", null, seriesVoltageExpression,
																						  createFeatureReferenceExpression(returnParameter, current));

		FeatureValues.setValue(returnParameter, powerExpression);

		return calculationDefinition;
	}

	private void createBatteryPowerAttribute(Package analysisPackage, CalculationDefinition calculationDefinition)
	{
		AttributeUsage batteryPower = createAttributeUsage(analysisPackage, "batteryPower");
		Subsettings.addSubsetted(batteryPower, findUnit("power", isqMechanicsLibrary));

		OperatorExpression voltageExpression = OperatorExpressions.createOperatorExpression(() -> elementsFactory, OperatorExpressions.L_BRACKET_OPERATOR, null, 1.5,
																							createFeatureReferenceExpression(batteryPower, findUnit("volt", siLibrary)));
		OperatorExpression batteryLifeExpression = OperatorExpressions.createOperatorExpression(() -> elementsFactory, OperatorExpressions.L_BRACKET_OPERATOR, null, 30,
																								createFeatureReferenceExpression(batteryPower,
																																 findUnit("ampere", siLibrary)));
		OperatorExpression currentExpression = OperatorExpressions.createOperatorExpression(() -> elementsFactory, "/", null, 2.1, batteryLifeExpression);

		InvocationExpression invocationExpression = InvocationExpressions.createInvocationExpression(calculationDefinition, null, voltageExpression, currentExpression);
		FeatureValues.setValue(batteryPower, invocationExpression);
	}

	private void createAnalysisComment(Package analysisPackage)
	{
		Comment comment = elementsFactory.createComment();
		comment.setBody("Note: current = average current (2.1 * 3600 [A * s]) / battery life (30 * 3600 [s]) ");
		Elements.setOwningMembership(comment, analysisPackage, null);
	}

	private void createNamespaceImport(Package owner, Namespace importedNamespace, @CheckForNull VisibilityKind visibility)
	{
		NamespaceImport namespaceImport = elementsFactory.createNamespaceImport();
		owner.getOwnedRelationship().add(namespaceImport);
		if (importedNamespace != null)
		{
			namespaceImport.setImportedNamespace(importedNamespace);
		}
		if (visibility != null)
		{
			namespaceImport.setVisibility(visibility);
		}
	}

	private void createNamespaceImports(Package owner, Collection<? extends Namespace> importedNamespaces, @CheckForNull VisibilityKind visibility)
	{
		importedNamespaces.forEach(importedNamespace -> createNamespaceImport(owner, importedNamespace, visibility));
	}

	private void createNamespaceImport(Package owner, Package importedNamespace)
	{
		createNamespaceImport(owner, importedNamespace, null);
	}

	private static <T extends Element> T initialize(T element, Element owner, String name)
	{
		element.setOwner(owner);
		element.setDeclaredName(name);
		return element;
	}

	private Package createPackage(Element owner, String name)
	{
		return initialize(elementsFactory.createPackage(), owner, name);
	}

	private PartUsage createPartUsage(Element owner, String name)
	{
		return initialize(elementsFactory.createPartUsage(), owner, name);
	}

	private PortUsage createPortUsage(Element owner, String name)
	{
		return initialize(elementsFactory.createPortUsage(), owner, name);
	}

	private ActionUsage createAction(Element owner, String name)
	{
		return initialize(elementsFactory.createActionUsage(), owner, name);
	}

	private ExhibitStateUsage createExhibitStateUsage(Element owner, String name)
	{
		return initialize(elementsFactory.createExhibitStateUsage(), owner, name);
	}

	private StateUsage createStateUsage(Element owner, String name)
	{
		return initialize(elementsFactory.createStateUsage(), owner, name);
	}

	private ItemDefinition createItemDefinition(Element owner, String name)
	{
		return initialize(elementsFactory.createItemDefinition(), owner, name);
	}

	private AttributeDefinition createAttributeDefinition(Element owner, String name)
	{
		return initialize(elementsFactory.createAttributeDefinition(), owner, name);
	}

	private RequirementUsage createRequirementUsage(Element owner, String name)
	{
		return initialize(elementsFactory.createRequirementUsage(), owner, name);
	}

	private VerificationCaseUsage createVerificationCaseUsage(Element owner, String name)
	{
		return initialize(elementsFactory.createVerificationCaseUsage(), owner, name);
	}

	private AttributeUsage createAttributeUsage(Element owner, String name)
	{
		return initialize(elementsFactory.createAttributeUsage(), owner, name);
	}

	private AttributeUsage createAttributeUsage(Element owner, String name, FeatureDirectionKind directionKind)
	{
		AttributeUsage attr = createAttributeUsage(owner, name);
		attr.setDirection(directionKind);
		return attr;
	}

	private AttributeUsage createAttributeUsage(Element owner, String name, Type type)
	{
		AttributeUsage attr = createAttributeUsage(owner, name);
		FeatureTypings.setType(attr, type);
		return attr;
	}

	private ItemUsage createItemUsage(Element owner, String name, FeatureDirectionKind directionKind)
	{
		ItemUsage itemUsage = initialize(elementsFactory.createItemUsage(), owner, name);
		itemUsage.setDirection(directionKind);
		return itemUsage;
	}

	private ReferenceUsage createReferenceUsage(Element owner, String name, @CheckForNull FeatureDirectionKind directionKind)
	{
		ReferenceUsage referenceUsage = initialize(elementsFactory.createReferenceUsage(), owner, name);
		if (directionKind != null)
		{
			referenceUsage.setDirection(directionKind);
		}
		return referenceUsage;
	}

	private RequirementUsage createRequirementUsage(Element owner, String name, String documentationBody)
	{
		RequirementUsage requirementUsage = createRequirementUsage(owner, name);
		createDocumentation(requirementUsage, documentationBody);
		return requirementUsage;
	}

	private RequirementUsage createRequirementUsage(Namespace owner, String name, EClass membershipType)
	{
		RequirementUsage requirementUsage = elementsFactory.createRequirementUsage();
		requirementUsage.setDeclaredName(name);
		Elements.setOwningMembership(requirementUsage, owner, membershipType);
		return requirementUsage;
	}

	private void createRequirements(Package contextPackage)
	{
		Package requirementsPackage = createPackage(contextPackage, "Requirements");
		RequirementUsage requirementUsage = createRequirementUsage(requirementsPackage, "locatePersonRequirement");
		createDocumentation(requirementUsage, "Provide a capability for an operator to task a rescue drone to locate a person and receive the location.");
	}

	private ConstraintUsage createRequirementConstraintUsage(RequirementUsage requirementUsage)
	{
		ConstraintUsage constraintUsage = elementsFactory.createConstraintUsage();
		RequirementConstraintMembership membership = Elements.setOwningMembership(constraintUsage, requirementUsage,
																				  SysMLPackage.eINSTANCE.getRequirementConstraintMembership());
		membership.setKind(RequirementConstraintKind.REQUIREMENT);
		return constraintUsage;
	}

	private void createDocumentation(Element owner, String documentationBody)
	{
		Documentation documentation = elementsFactory.createDocumentation();
		documentation.setOwner(owner);
		documentation.setBody(documentationBody);
	}

	private PerformActionUsage createPerformActionUsage(List<Feature> chain)
	{
		PerformActionUsage performActionUsage = elementsFactory.createPerformActionUsage();
		ReferenceSubsettings.setReferenced(performActionUsage, chain);
		return performActionUsage;
	}

	private PerformActionUsage createPerformActionUsage(Element owner, List<Feature> chain)
	{
		PerformActionUsage performActionUsage = createPerformActionUsage(chain);
		performActionUsage.setOwner(owner);
		return performActionUsage;
	}

	private PerformActionUsage createPerformActionUsage(Element owner, Feature feature)
	{
		return createPerformActionUsage(owner, List.of(feature));
	}

	private AllocationUsage createAllocationUsage(Namespace owner, List<Feature> source, List<Feature> target)
	{
		AllocationUsage allocationUsage = elementsFactory.createAllocationUsage();
		Elements.setOwningMembership(allocationUsage, owner, null);
		setConnectorEnds(allocationUsage, source, target);
		return allocationUsage;
	}

	private FlowUsage createFlowUsage(Element owner, List<Feature> source, List<Feature> target)
	{
		FlowUsage flowUsage = elementsFactory.createFlowUsage();
		flowUsage.setOwner(owner);

		Feature sourceEnd = Connectors.getOrCreateEndFeature(flowUsage, Connectors.SOURCE_INDEX);
		Feature targetEnd = Connectors.getOrCreateEndFeature(flowUsage, Connectors.TARGET_INDEX);

		Connectors.setEndChain(sourceEnd, List.of(source.getFirst()));
		Connectors.setEndChain(targetEnd, List.of(target.getFirst()));

		Flows.setRedefinedSourceOutputFeature(flowUsage, source.getLast());
		Flows.setRedefinedTargetInputFeature(flowUsage, target.getLast());

		return flowUsage;
	}

	private ConnectionUsage createConnectionUsageWithFlowUsage(Element owner, List<Feature> source, List<Feature> target, Feature flowUsageSource,
															   Feature flowUsageTarget,
															   Type payloadType)
	{
		ConnectionUsage connectionUsage = elementsFactory.createConnectionUsage();
		connectionUsage.setOwner(owner);

		Feature sourceEnd = Connectors.getOrCreateEndFeature(connectionUsage, Connectors.SOURCE_INDEX);
		Feature targetEnd = Connectors.getOrCreateEndFeature(connectionUsage, Connectors.TARGET_INDEX);

		Connectors.setSourceChain(connectionUsage, source);
		Connectors.setTargetChain(connectionUsage, target);

		FlowUsage flowUsage = createFlowUsage(connectionUsage, List.of(sourceEnd, flowUsageSource), List.of(targetEnd, flowUsageTarget));
		Payloads.getPayload(new PayloadsParams(flowUsage).setCreate(true).setPayloadType(payloadType).setOwned(true));

		return connectionUsage;
	}

	private BindingConnectorAsUsage createBindingConnectorAsUsage(Element owner, List<Feature> source, List<Feature> target)
	{
		BindingConnectorAsUsage bindingConnectorAsUsage = elementsFactory.createBindingConnectorAsUsage();
		bindingConnectorAsUsage.setOwner(owner);
		setConnectorEnds(bindingConnectorAsUsage, source, target);
		return bindingConnectorAsUsage;
	}

	private static void setConnectorEnds(Connector connector, List<Feature> source, List<Feature> target)
	{
		Feature sourceEnd = Connectors.getOrCreateEndFeature(connector, Connectors.SOURCE_INDEX);
		Feature targetEnd = Connectors.getOrCreateEndFeature(connector, Connectors.TARGET_INDEX);
		Connectors.setEndChain(sourceEnd, source);
		Connectors.setEndChain(targetEnd, target);
	}

	private static void setConnectorTargetEnd(Connector connector, List<Feature> target)
	{
		Connectors.setEndChain(Connectors.getOrCreateEndFeature(connector, Connectors.TARGET_INDEX), target);
	}

	private void createSuccessionAsUsage(Element owner, Feature source, Feature target)
	{
		SuccessionAsUsage successionAsUsage = elementsFactory.createSuccessionAsUsage();
		successionAsUsage.setOwner(owner);
		setConnectorEnds(successionAsUsage, Collections.singletonList(source), Collections.singletonList(target));
	}

	private TransitionUsage createTransitionUsageWithSuccession(Element owner, Feature source, Feature target, @CheckForNull String name)
	{
		TransitionUsage transitionUsage = elementsFactory.createTransitionUsage();
		transitionUsage.setOwner(owner);
		if (name != null)
		{
			transitionUsage.setDeclaredName(name);
		}

		Transitions.getOrCreateSourceParameter(transitionUsage);
		Succession succession = Transitions.getOrCreateSuccession(transitionUsage);
		Transitions.setSourceChain(transitionUsage, succession, Collections.singletonList(source));
		setConnectorTargetEnd(succession, Collections.singletonList(target));

		return transitionUsage;
	}

	private void createTransitionUsageWithSuccession(Element owner, Feature source, Feature target)
	{
		createTransitionUsageWithSuccession(owner, source, target, null);
	}

	private void createTransitionUsageWithAcceptActionUsage(ExhibitStateUsage stateUsage, StateUsage source, StateUsage target, String transitionName,
															PortUsage portUsage, @CheckForNull String parameterName)
	{
		TransitionUsage transitionUsage = createTransitionUsageWithSuccession(stateUsage, source, target, transitionName);
		Parameters.createInputParameter(transitionUsage);
		createAcceptActionUsage(transitionUsage, portUsage, parameterName);
	}

	private void createAcceptActionUsage(TransitionUsage transitionUsage, Feature receiver, @CheckForNull String parameterName)
	{
		AcceptActionUsage acceptActionUsage = elementsFactory.createAcceptActionUsage();
		TransitionFeatureMembership membership = Elements.setOwningMembership(acceptActionUsage, transitionUsage,
																			  SysMLPackage.eINSTANCE.getTransitionFeatureMembership());
		membership.setKind(TransitionFeatureKind.TRIGGER);

		Feature parameter = Parameters.createInputParameter(acceptActionUsage);
		if (parameterName != null)
		{
			parameter.setDeclaredName(parameterName);
		}

		FeatureTypings.setType(parameter, searchCmd);
		Feature receiveParameter = AcceptActions.getOrCreateReceiverParameter(acceptActionUsage);
		createFeatureReferenceExpression(receiveParameter, receiver);
	}

	private FeatureReferenceExpression createFeatureReferenceExpression(Namespace namespace)
	{
		FeatureReferenceExpression referenceExpression = elementsFactory.createFeatureReferenceExpression();
		Elements.setOwningMembership(referenceExpression, namespace, KerMLPackage.eINSTANCE.getFeatureValue());
		return referenceExpression;
	}

	private FeatureReferenceExpression createFeatureReferenceExpression(Feature owner, Feature feature)
	{
		FeatureReferenceExpression referenceExpression = createFeatureReferenceExpression(owner);
		Membership membership = elementsFactory.createMembership();
		membership.setOwner(referenceExpression);
		membership.setMemberElement(feature);
		return referenceExpression;
	}

	private static AttributeUsage findUnit(String name, AbstractLibrary library)
	{
		return requireLibraryElement(name, library, AttributeUsage.class);
	}

	private static <T extends Element> T requireLibraryElement(String name, AbstractLibrary library, Class<T> clazz)
	{
		return library.getLibraryPackages().stream()
				.map(pkg -> findElement(pkg, name, clazz))
				.filter(Objects::nonNull)
				.findFirst()
				.orElseThrow(() -> new IllegalStateException("Could not find library element '" + name + "' of type " + clazz.getSimpleName()));
	}

	@CheckForNull
	private static <T extends Element> T findElement(Element context, String name, Class<T> clazz)
	{
		return Finder.byQualifiedName().find(context, name, clazz);
	}

	private static void createSubject(Type owner, Feature type, String name)
	{
		Usage subject = Subjects.createSubject(owner, 0);
		subject.setDeclaredName(name);
		Subsettings.addSubsetted(subject, type);
	}

	private void createVerificationUsageObjective(VerificationCaseUsage verificationCaseUsage, String body, List<Feature> requirements)
	{
		RequirementUsage objective = Objectives.createObjectiveRequirement(verificationCaseUsage);
		createDocumentation(objective, body);
		RequirementUsage requirementUsage = createRequirementUsage(objective, EMPTY_NAME, SysMLPackage.eINSTANCE.getRequirementVerificationMembership());
		ReferenceSubsettings.setReferenced(requirementUsage, requirements);
	}

	private void createMetaData(VerificationCaseUsage verificationCaseUsage)
	{
		MetadataDefinition verificationMethod = requireLibraryElement("VerificationMethod", verificationCasesLibrary, MetadataDefinition.class);
		MetadataUsage metadataUsage = createMetaDataUsage(verificationCaseUsage, verificationMethod);
		ReferenceUsage referenceUsage = createReferenceUsage(metadataUsage, EMPTY_NAME, null);
		Redefinitions.setRedefined(referenceUsage, findElement(verificationMethod, "kind", AttributeUsage.class));

		EnumerationDefinition verificationMethodKind = requireLibraryElement("VerificationMethodKind", verificationCasesLibrary, EnumerationDefinition.class);
		OperatorExpression expression = SequenceExpressions.createCommaOperatorExpression(
				createFeatureReferenceExpression(referenceUsage, findElement(verificationMethodKind, "test", EnumerationUsage.class)),
				createFeatureReferenceExpression(referenceUsage, findElement(verificationMethodKind, "analyze", EnumerationUsage.class))
		);
		Elements.setOwningMembership(expression, referenceUsage, KerMLPackage.eINSTANCE.getFeatureValue());
	}

	private MetadataUsage createMetaDataUsage(Element owner, MetadataDefinition definition)
	{
		MetadataUsage metadataUsage = elementsFactory.createMetadataUsage();
		metadataUsage.setOwner(owner);
		FeatureTypings.setType(metadataUsage, definition);
		return metadataUsage;
	}

	// Simple data holders for components
	private record OperatorSubsystem(PartUsage operator, PortUsage searchCmdPort, ItemUsage searchCmdOut,
									 PortUsage locationPort, ItemUsage locationIn)
	{
	}

	private record RescueDroneSubsystem(PartUsage rescueDronePart, PortUsage searchCmdPort, ItemUsage searchCmdIn,
										PortUsage locationPort, ReferenceUsage locationOut)
	{
	}

	private record EnvironmentSubsystem(PartUsage environment, PartUsage interferenceSource,
										PortUsage incidentLocationPort, ItemUsage incidentLocationIn,
										PortUsage degradedLocationPort, ItemUsage degradedLocationOut)
	{
	}

	private record ProvideDCPwrResult(ActionUsage action, AttributeUsage dcPwrOut)
	{
	}

	private record ConnectDCPwrResult(ActionUsage action, ItemUsage searchCmdIn, AttributeUsage dcPwrIn,
									  AttributeUsage dcPwrOut)
	{
	}

	private record DetectTargetResult(ActionUsage action, AttributeUsage dcPwrIn, ItemUsage locationOut)
	{
	}

	private record TransmitLocationResult(ActionUsage action, ItemUsage locationIn, ItemUsage locationOut)
	{
	}
}