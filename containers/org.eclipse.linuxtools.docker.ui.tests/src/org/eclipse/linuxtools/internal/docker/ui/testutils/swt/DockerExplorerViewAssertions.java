/*******************************************************************************
 * Copyright (c) 2015, 2026 Red Hat.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *     Red Hat - Initial Contribution
 *******************************************************************************/

package org.eclipse.linuxtools.internal.docker.ui.testutils.swt;

import org.assertj.core.api.AbstractAssert;
import org.eclipse.linuxtools.internal.docker.ui.views.DockerExplorerView;
import org.eclipse.swtbot.swt.finder.finders.UIThreadRunnable;

/**
 * Custom assertions on an {@link DockerExplorerView}.
 */
public class DockerExplorerViewAssertions extends AbstractAssert<DockerExplorerViewAssertions, DockerExplorerView> {

	protected DockerExplorerViewAssertions(final DockerExplorerView actual) {
		super(actual, DockerExplorerViewAssertions.class);
	}

	public static DockerExplorerViewAssertions assertThat(final DockerExplorerView actual) {
		return new DockerExplorerViewAssertions(actual);
	}

	public DockerExplorerViewAssertions isEmpty() {
		isNotNull();
		// the view switches panes in asyncExec runnables, so read its state
		// on the UI thread once those ran
		if (UIThreadRunnable.syncExec(actual::isShowingConnectionsPane)) {
			failWithMessage("Expected Docker Explorer View to show the explanation pane but it did not");
		}
		return this;
	}

	public DockerExplorerViewAssertions isNotEmpty() {
		isNotNull();
		if (!UIThreadRunnable.syncExec(actual::isShowingConnectionsPane)) {
			failWithMessage("Expected Docker Explorer View to show the connections pane but it did not");
		}
		return this;
	}
}
