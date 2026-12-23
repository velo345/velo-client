package net.veloclient.velo.client.modules.qol;

public class ParticleBudgetTest {
	public static void main(String[] args) {
		ParticleBudget budget = new ParticleBudget();
		assert !budget.accept(-1, 3, 5);
		assert !budget.accept(Integer.MAX_VALUE, 3, 5);
		assert budget.accept(3, 3, 5);
		assert !budget.accept(3, 3, 5);
		assert budget.accept(0, 3, 5);
		assert budget.accept(1, 3, 5);
		assert !budget.accept(0, 3, 5);
		budget.reset();
		assert budget.accept(3, 3, 5);
	}
}
