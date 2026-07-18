module org.rbxslicer.material
{
	requires javafx.graphics;
	requires javafx.controls;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;

	exports org.rbxslicer.material;

	opens org.rbxslicer.material to com.fasterxml.jackson.databind;
}
