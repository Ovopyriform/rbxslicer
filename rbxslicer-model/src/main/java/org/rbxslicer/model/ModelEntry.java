package org.rbxslicer.model;

/**
 * A model as it appears in one {@link ModelLibrary}, paired with that library's
 * {@link ModelOrigin} and writability. Never serialized (a library's manifest stores
 * {@code List<RbxModel>}, not entries), so unlike {@link RbxModel} this carries no Jackson
 * annotations.
 */
public final class ModelEntry
{
	private final RbxModel model;
	private final ModelOrigin origin;
	private final boolean writable;

	public ModelEntry(RbxModel model, ModelOrigin origin, boolean writable)
	{
		this.model = model;
		this.origin = origin;
		this.writable = writable;
	}

	public RbxModel getModel() { return model; }
	public ModelOrigin getOrigin() { return origin; }

	/** Whether this entry's catalog metadata can be edited — {@code USER} origin in a writable library. */
	public boolean isMutable() { return origin == ModelOrigin.USER && writable; }

	/**
	 * Whether this entry can be removed from the library — currently the same condition as
	 * {@link #isMutable()} ({@code USER} origin in a writable library), kept as its own method
	 * since editing and deleting are distinct capabilities that could diverge later.
	 */
	public boolean isDeletable() { return isMutable(); }

	@Override
	public String toString()
	{
		return "ModelEntry{" + "model=" + model + ", origin=" + origin + ", writable=" + writable + '}';
	}
}
