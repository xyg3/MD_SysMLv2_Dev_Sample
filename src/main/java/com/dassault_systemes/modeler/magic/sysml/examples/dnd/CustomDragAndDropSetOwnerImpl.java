package com.dassault_systemes.modeler.magic.sysml.examples.dnd;

import com.dassault_systemes.modeler.foundation.diagram.ui.dnd.DragAndDropDiagramHandler;
import com.dassault_systemes.modeler.foundation.editing.Editing;
import com.dassault_systemes.modeler.foundation.project.ModelElementProject;
import com.dassault_systemes.modeler.kerml.model.Elements;
import com.dassault_systemes.modeler.kerml.model.kerml.Element;
import com.dassault_systemes.modeler.kerml.model.kerml.Namespace;
import com.nomagic.magicdraw.uml.symbols.AbstractDiagramPresentationElement;
import com.nomagic.magicdraw.uml.symbols.PresentationElement;

import javax.annotation.CheckForNull;
import java.awt.*;
import java.util.List;

/**
 * This class provides a custom implementation of the {@link DragAndDropDiagramHandler} interface.
 * It handles the drag and drop operations for elements in a diagram, specifically changing the ownership of an element.
 *
 * @author Smithin Venugopal
 */
public class CustomDragAndDropSetOwnerImpl implements DragAndDropDiagramHandler<Element, AbstractDiagramPresentationElement>
{
	/**
	 * Returns a description of the custom drag and drop action.
	 *
	 * @return A string describing the custom drag and drop action.
	 */
	@Override
	public String getDescription()
	{
		return "Custom Drag and Drop action to set the owner of an element";
	}

	/**
	 * Determines if the drag and drop operation will be accepted at the specified location.
	 * The operation will be accepted if there is one element being dragged and the dragged element's owner is different from the element over which the drop will occur.
	 *
	 * @param location        The point where the drop will occur.
	 * @param elementOver     The presentation element over which the drop will occur.
	 * @param draggedElements The list of elements being dragged.
	 * @param diagram         The diagram where the drop will occur.
	 * @return True if the drop will be accepted, false otherwise.
	 */
	@Override
	public boolean willAcceptDrop(Point location, @CheckForNull PresentationElement elementOver, @CheckForNull List<Element> draggedElements,
								  AbstractDiagramPresentationElement diagram)
	{
		return isValidDrop(elementOver, draggedElements);
	}

	/**
	 * Handles the drop operation at the specified location.
	 * The operation changes the ownership of the dragged element to the namespace of the element over which the drop will occur.
	 *
	 * @param location        The point where the drop will occur.
	 * @param elementOver     The presentation element over which the drop will occur.
	 * @param draggedElements The list of elements being dragged.
	 * @param diagram         The diagram where the drop will occur.
	 * @return True if the drop was successful, false otherwise.
	 */
	@Override
	public boolean drop(Point location, @CheckForNull PresentationElement elementOver, @CheckForNull List<Element> draggedElements,
						AbstractDiagramPresentationElement diagram)
	{
		if (isValidDrop(elementOver, draggedElements))
		{
			Namespace namespace = (Namespace) elementOver.getModelElement();
			Element draggedElement = draggedElements.getFirst();

			Editing.getInstance(ModelElementProject.getProject(draggedElement))
					.execute("Change owner of element", () -> Elements.setOwningMembership(draggedElement, namespace, null));
			return true;
		}

		return false;
	}

	/**
	 * Checks if the drop operation is valid.
	 * The operation is valid if there is one element being dragged and the dragged element's owner is different from the element over which the drop will occur.
	 *
	 * @param elementOver     The presentation element over which the drop will occur.
	 * @param draggedElements The list of elements being dragged.
	 * @return True if the drop is valid, false otherwise.
	 */
	private static boolean isValidDrop(@CheckForNull PresentationElement elementOver, @CheckForNull List<Element> draggedElements)
	{
		if (elementOver != null && draggedElements != null && draggedElements.size() == 1)
		{
			Element element = (Element) elementOver.getModelElement();
			Element draggedElement = draggedElements.getFirst();
			return draggedElement.getOwner() != element;
		}

		return false;
	}
}