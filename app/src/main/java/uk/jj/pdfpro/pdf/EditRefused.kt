package uk.jj.pdfpro.pdf

/** An edit refused for a reason the person can act on; its message is shown as it is. */
class EditRefused(message: String) : Exception(message)
