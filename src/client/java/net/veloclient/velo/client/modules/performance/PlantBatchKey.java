package net.veloclient.velo.client.modules.performance;

/** Where the camera was when a draw list was made (TurboPlantBatchMixin puts it on Sodium's list). */
public interface PlantBatchKey {
	long velo$cameraKey();

	void velo$cameraKey(long key);
}
