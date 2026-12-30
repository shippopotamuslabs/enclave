package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import androidx.compose.ui.graphics.asImageBitmap
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import java.util.Base64

// Page-one render of the committed fixture PDF (library/fixture.pdf in the
// unit-test resources; rendered with pdftoppm). Robolectric cannot run the
// live PdfRenderer, so the studio screenshot harness stands in the page PNG
// the production adapter would produce for the same bytes (ENC-1314).
private val viewerFixturePagePng: ByteArray =
    Base64
        .getDecoder()
        .decode(
        "iVBORw0KGgoAAAANSUhEUgAAAf4AAAKUCAIAAABqis3TAAAT1UlEQVR4nO3be2yVd+HH8VO60tKuQBmwoeBcYC5MN8GNS6PBiQ5C" +
        "gGk25DLcHM6YqfESZ0YmCRkRLxiXzEz3zzYV5Q41msi2OOJlE4OwtQNcxy64ixh3YVy0jJ6W9vz+OPGkPxAGmvwcv8/r9dd5vuf5" +
        "Pt/ntMn7tM9zTlWpVCoAkKTff/sEAPi/Jv0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHi" +
        "SD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQD" +
        "xJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ccszv9R44cGTFiRFNT0759+/qOr1ix4pJLLjlx/89/" +
        "/vNNTU133XXXceP33ntvU1PTJz/5yTNafcqUKffee+8pdti2bVtTU1OxWDxufMOGDU19DBky5LLLLlu8eHFHR8epV/zud7979dVX" +
        "n9FJApzonP/2CfxHfv7zn+/fv7+urm7dunVf/epXK+OdnZ1///vfT9z/jTfeOHz48KpVq7785S/3HV+zZs3hw4ffeOONM1r9H//4" +
        "R1dX1yl26OnpOXTo0Inj3d3dhw4d2rhx44ABA8qbO3fu/OY3v7l///7777//FAcsFotv+vYA8KbO7vSvWrVq+vTpTU1Na9as6Zv+" +
        "U5g4ceKOHTv27t07evTo8sgrr7zy6KOPTpo06bg9u7q6ampqqqqqThzv37//vzx4Z2dnbW3tiVP+pRkzZjQ0NJQff+xjH3v11VfX" +
        "rl17XPo7Ozvr6upOcZBjx44VCoVzzjn+99jb21ssFstvLaczfrK1urq6+vXrd+LxgbPaWXzB59VXX92yZcsNN9wwd+7ctra2p556" +
        "6nRmjRgxYsqUKevXr6+MtLS0TJgw4Z3vfGdlpK2tbdKkSQ0NDYMHD164cOHBgwfL408//fQHPvCBhoaG4cOHf/vb3y6VSpUpv/3t" +
        "by+//PKGhobGxsbTfBM6zvnnn9/Y2Fh+fPTo0c9+9rNDhgwZMGDAuHHjWltbT9z/xRdfnD59emNjY11d3axZsyon2d7ePnXq1Pr6" +
        "+vr6+tGjR//iF78ojx86dGju3Lnl8bFjxz7yyCOnXmvXrl3Nzc0DBgyoq6ubOnXqX//613/jRQFvTWdx+tetW1dfX3/NNddMmzZt" +
        "0KBBa9euPc2J8+bN27BhQ2Vzw4YNc+fOrWweOHDgQx/60KWXXtre3v7ggw+2tbUtXLiwUCh0dnZ++MMfrq2t3bFjx+bNm1taWnbv" +
        "3l2e0t7efvXVVy9YsOD555/ftGnT2rVrv/GNb5zRa9m7d+/q1as//vGPlzc/9alPbd26dfPmzXv37m1ubv7oRz/6yiuv9N2/WCxe" +
        "ddVVgwYN2rlz52OPPXbo0KEFCxb09vaWX92xY8ceeeSRJ598srm5+cYbbyyP33777du3b3/44Yfb29vHjBnziU984tRrzZs3r6mp" +
        "6Yknnnj00UdfeOGFr33ta2f0ioC3tNJZa+LEiTfffHP58Y033jh69OjKU3fccccFF1xw4pSbbrqpfGmlurp6z549pVLpb3/7W3V1" +
        "9UsvvTR//vw5c+aUSqUVK1aMHDmyq6urPGXr1q2FQuGpp55auXJlfX39a6+9Vh5/+umnq6qqvv/975dXnz17dmWVlStX1tXVdXZ2" +
        "/v73vy8UCp2dncedxqpVqwqFwqBBgwYPHjx48ODyZZ+ZM2d2d3eXSqW9e/dWVVU9/vjj5Z17enrGjBmzbNmyUqm0fPnyyZMnl0ql" +
        "H/7wh8OHDz969Gh5nxdffLFQKPzud78rn397e3t5vHwC+/fvL5VKH/zgB6+77rry+L59+zZt2tTT03OytY4dO1ZdXX333XeXx9va" +
        "2n7961+fwe8GeGs7W6/hPvvss9u3b7/kkkvuvPPOQqFQLBb37t27ffv2iRMnvuncYcOGTZ06df369UuXLm1paZk0adKoUaMqz+7Z" +
        "s6e5ubmmpqa8OXny5Jqamj179rS3t48fP37o0KHl8Xe9611ve9vbyo937drV2Nh4++23lzdffvnlzs7O4z50dKL77ruvfM29p6fn" +
        "iSee+PrXv/7Tn/500aJFu3fvrqqq2rBhw8aNG/u+3r5zd+3aNWDAgGXLllVG+vfv/+yzz06ZMuW2227btm3bPffcs2fPngceeKCy" +
        "ww033PCZz3xm/Pjx11577bRp06677rpCoXCytaqrqxcuXPilL31p8+bNM2bMmDVr1rhx4970BwucLc7WCz6rV69uaGh47bXXtmzZ" +
        "smXLlsOHDzc0NKxZs+Y0p8+dO7d8uX/jxo19r/YUCoWjR4/W1tZWNvv161dbW3vkyJHu7u7j7oJWNjs6OhobG8/9pzFjxixfvnzg" +
        "wIGnPocZM2bMnDlz5syZ11xzzdKlS2fPnt3S0lI+Wv/+/fsesPzPSt+5HR0d9fX15/axdOnS9773vceOHZszZ86sWbN27Njxjne8" +
        "Y8mSJZUpN998886dO2fOnPnggw82NzdfddVVnZ2dp1hr5cqVDz300EUXXfSDH/xg9OjRixcvPs2fLfDWd7b+1b969er58+ffd999" +
        "lZFFixatX7/+zjvvrK6uftPp11577ec+97mHH35469at5csvFaNHj/7lL39Z2Xz++ec7OjrGjBlT/lRo5eM9Bw4ceOmllypTLr74" +
        "4kpnn3vuua1btw4bNuyZZ545/Vc0cuTIHTt2lI9WLBbLt17LT23YsOHiiy8+7iR37NhRWfHIkSPr1q278MILt23b9rOf/exPf/rT" +
        "pZdeWigU2traKlNaWlquuOKK5cuXl8evvPLKBx544GRrHTx48Fe/+tXs2bPLXyO4++67v/jFL952223nnXfe6b8i4C3rrPyr/49/" +
        "/ONzzz13/fXX9x2cP3/+yy+//Jvf/OZ0jjBkyJCPfOQjn/70pydPnjxy5Mi+T11//fW7d+8uv6l0dXV95StfGTt27JVXXjlnzpyO" +
        "jo4lS5aUSqWenp5bb721u7u7POWmm266//77y5+ZOXDgwLx58zZt2nSmL+rcc899/fXXC4XChAkTxo4de8sttxSLxVKp9JOf/GTe" +
        "vHnHfYFgwYIFe/bsueuuu0qlUrFYvPXWWxcvXjxw4MCOjo5SqVS+r3vkyJEVK1YUCoXyeS5btmzJkiXlD4OWbyoMGzbsZGv19PQs" +
        "WLBg5cqVhUKht7e3/B9P5QNIwFnvv3mj4d/1hS98YcSIET09PX0Hu7u7hw4dumjRotKb3eYtP/7xj39cKBS+973vlTcrt3lLpdI9" +
        "99zTv3//t7/97Y2NjRdeeOFjjz1WHl+/fn19fX1TU9OgQYOmT58+bdq08m3e3t7e8nfERo0adc4557znPe/Zt29f6Z93WU92m7ec" +
        "6YrVq1cXCoWHHnqoVCq1trZedNFFAwYMOP/882tqar7zne+U96nc5i0fpKGhYejQoY2NjUOHDt2yZUupVCoWi+9///tramrGjx9/" +
        "wQUXfOtb3xo4cODll1/e1dW1efPmxsbGIUOGjBw5sqqq6pZbbikf52Rr3XHHHf369Rs1alRTU1N9ff2PfvSjM/gNAW9tVaU+H06n" +
        "Yv/+/a2trQMHDhw3blzfS/wHDhx4/PHHhw8fftlll/Xr97/+Z/rLX/6ya9eu8847b+LEicc99W/o7OzcuXPn66+/Pm7cuMr95OMc" +
        "PHiwtbW1qqpqwoQJlT/Je3t7//CHPxw5cuSKK64YOnTon//852eeeWb69OlVVVUHDhxobW0tFovvfve7+36P4WRrvfDCC08++WRt" +
        "be373ve+yhUh4P8B6QeIc1Ze6wfgPyH9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/" +
        "QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SR" +
        "foA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeI" +
        "I/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIP" +
        "EEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGk" +
        "HyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHi" +
        "SD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQD" +
        "xJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzp" +
        "B4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA4" +
        "0g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0A" +
        "caQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6" +
        "AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO" +
        "9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9A" +
        "HOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+" +
        "gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj" +
        "/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8Q" +
        "R/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQf" +
        "II70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJI" +
        "P0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APE" +
        "kX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkH" +
        "iCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjS" +
        "DxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBx" +
        "pB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB" +
        "4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70" +
        "A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac" +
        "6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6A" +
        "ONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH+gHiSD9AHOkHiCP9" +
        "AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8gjvQDxJF+gDjSDxBH" +
        "+gHiSD9AHOkHiCP9AHGkHyCO9APEkX6AONIPEEf6AeJIP0Ac6QeII/0AcaQfII70A8SRfoA40g8QR/oB4kg/QBzpB4gj/QBxpB8g" +
        "jvQDxJF+gDjSDxDnfwBpeEMRyogGjAAAAABJRU5ErkJggg=="
        )


private fun viewerStateLoading() =
    LibraryDocumentViewerUiState(
        itemId = "html-1",
        title = "Living Playbook",
        content = LibraryDocumentContent.Loading,
    )

private fun viewerStateHtml(snackbarMessage: String? = null) =
    LibraryDocumentViewerUiState(
        itemId = "html-1",
        title = "Living Playbook",
        content =
            LibraryDocumentContent.Html(
                htmlText = "<html><body><h1>Playbook</h1></body></html>",
                initialStateJson = "{\"checked\":true}",
            ),
        pinnedToHistory = true,
        snackbarMessage = snackbarMessage,
    )

private fun viewerStatePdf() =
    LibraryDocumentViewerUiState(
        itemId = "pdf-1",
        title = "Quarterly Plan.pdf",
        content = LibraryDocumentContent.Pdf(pageCount = 2, pdfPages = viewerPdfPages),
    )

private val viewerPdfPages: Map<Int, androidx.compose.ui.graphics.ImageBitmap> =
    mapOf(
        0 to requireNotNull(android.graphics.BitmapFactory.decodeByteArray(viewerFixturePagePng, 0, viewerFixturePagePng.size)).asImageBitmap(),
        1 to requireNotNull(android.graphics.BitmapFactory.decodeByteArray(viewerFixturePagePng, 0, viewerFixturePagePng.size)).asImageBitmap(),
    )

private fun viewerStateError() =
    LibraryDocumentViewerUiState(
        itemId = "docx-1",
        title = "Quarterly Plan.docx",
        content = LibraryDocumentContent.Error("This document type cannot be opened here."),
    )

@Composable
private fun DocumentViewerScene(state: LibraryDocumentViewerUiState) {
    Box(modifier = Modifier.size(360.dp, 640.dp)) {
        LibraryDocumentViewerContent(
            state = state,
            callbacks = LibraryDocumentViewerCallbacks(),
        )
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Loading Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentViewerLoadingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DocumentViewerScene(state = viewerStateLoading())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Loading Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentViewerLoadingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DocumentViewerScene(state = viewerStateLoading())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Html Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentViewerHtmlTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DocumentViewerScene(state = viewerStateHtml())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Html Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentViewerHtmlTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DocumentViewerScene(state = viewerStateHtml())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Html Snackbar Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentViewerHtmlSnackbarTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DocumentViewerScene(state = viewerStateHtml(snackbarMessage = "Could not save document state"))
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Html Snackbar Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentViewerHtmlSnackbarTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DocumentViewerScene(state = viewerStateHtml(snackbarMessage = "Could not save document state"))
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Pdf Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentViewerPdfTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DocumentViewerScene(state = viewerStatePdf())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Pdf Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentViewerPdfTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DocumentViewerScene(state = viewerStatePdf())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Error Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentViewerErrorTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DocumentViewerScene(state = viewerStateError())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Error Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentViewerErrorTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DocumentViewerScene(state = viewerStateError())
    }
}
