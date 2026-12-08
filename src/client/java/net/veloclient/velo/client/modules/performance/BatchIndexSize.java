package net.veloclient.velo.client.modules.performance;

/** The index count of a kept draw list (TurboBatchSizeMixin puts it on Sodium's list). 0: not counted. */
public interface BatchIndexSize {
	int velo$indexSize();

	void velo$indexSize(int size);
}
